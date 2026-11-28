#!/usr/bin/env python3
"""
Bagimsiz Python SYNC_V1 dogrulayicisi (yalnizca docs/SYNC_V1.md spesifikasyonundan yazildi).
Kotlin SyncCodec/SyncEngine kodundan bagimsiz olarak docs/golden/sync_vectors.json dosyasini dogrular.
"""
import json
import struct
import sys
from pathlib import Path
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.asymmetric.utils import encode_dss_signature

MAGIC = b"CB"
SYNC_VERSION = 1
FRAME_SUMMARY = 0x01
FRAME_TRANSFER = 0x02
HOP_DOMAIN = b"CB_SYNC_HOP_V1"
ACK_DOMAIN = b"CB_SERVER_ACK_V1"


def verify_ecdsa_raw64(pub_x509: bytes, data: bytes, raw64: bytes) -> bool:
    if len(raw64) != 64:
        return False
    pub = serialization.load_der_public_key(pub_x509)
    r = int.from_bytes(raw64[:32], "big")
    s = int.from_bytes(raw64[32:], "big")
    der_sig = encode_dss_signature(r, s)
    try:
        pub.verify(der_sig, data, ec.ECDSA(hashes.SHA256()))
        return True
    except Exception:
        return False


def decode_summary(raw: bytes, max_bytes: int = 1024) -> dict:
    if len(raw) < 10 or len(raw) > max_bytes:
        raise ValueError(f"summary length out of bounds: {len(raw)}")
    if raw[0:2] != MAGIC:
        raise ValueError("bad magic")
    if raw[2] != SYNC_VERSION or raw[3] != FRAME_SUMMARY:
        raise ValueError("bad version or frame_type")
    page_idx, total_pages, entry_count, ack_count = struct.unpack(">HHBB", raw[4:10])
    if total_pages < 1 or page_idx >= total_pages:
        raise ValueError("bad pagination")
    if entry_count > 64 or ack_count > 64:
        raise ValueError("count limit exceeded")
    expected = 10 + entry_count * 19 + ack_count * 16
    if len(raw) != expected:
        raise ValueError(f"length mismatch: expected={expected}, got={len(raw)}")
    pos = 10
    entries = []
    for _ in range(entry_count):
        msg_id = raw[pos:pos + 16]
        seq, hop, flags = struct.unpack(">BBB", raw[pos + 16:pos + 19])
        if (flags & ~0x03) != 0:
            raise ValueError(f"reserved summary flags set: 0x{flags:02x}")
        entries.append({"message_id": msg_id.hex(), "seq": seq, "hop": hop, "tombstone": bool(flags & 1), "acked": bool(flags & 2)})
        pos += 19
    acks = []
    for _ in range(ack_count):
        acks.append(raw[pos:pos + 16].hex())
        pos += 16
    return {"entries": entries, "acks": acks}


def decode_transfer(raw: bytes, carrier_pub: bytes, server_pub: bytes, max_bytes: int = 4096, ttl_hop: int = 3) -> dict:
    if len(raw) < 7 or len(raw) > max_bytes:
        raise ValueError(f"transfer length out of bounds: {len(raw)}")
    if raw[0:2] != MAGIC or raw[2] != SYNC_VERSION or raw[3] != FRAME_TRANSFER:
        raise ValueError("bad header")
    flags, rec_count, ack_count = struct.unpack(">BBB", raw[4:7])
    if (flags & ~0x01) != 0:
        raise ValueError("reserved transfer flags set")
    multi_hop = bool(flags & 0x01)
    max_hop = ttl_hop if multi_hop else 1
    if rec_count > 16 or ack_count > 16:
        raise ValueError("record/ack count limit exceeded")
    pos = 7
    records = []
    for _ in range(rec_count):
        if pos + 7 > len(raw):
            raise ValueError("truncated record header")
        hop, batt, sightings, is_tomb, plen = struct.unpack(">BBHBH", raw[pos:pos + 7])
        pos += 7
        if hop > max_hop:
            raise ValueError(f"hop exceeded: {hop} > {max_hop}")
        if batt != 0xFF and batt > 100:
            raise ValueError(f"invalid battery: {batt}")
        if sightings < 1 or is_tomb not in (0, 1) or not (129 <= plen <= 200):
            raise ValueError("invalid record field")
        if pos + plen + 8 + 4 + 64 > len(raw):
            raise ValueError("truncated record body")
        payload = raw[pos:pos + plen]
        pos += plen
        carrier_id = raw[pos:pos + 8]
        pos += 8
        hop_ts = struct.unpack(">I", raw[pos:pos + 4])[0]
        pos += 4
        carrier_sig = raw[pos:pos + 64]
        pos += 64
        msg_id = payload[10:26]
        hop_input = HOP_DOMAIN + msg_id + bytes([hop]) + carrier_id + struct.pack(">I", hop_ts)
        if not verify_ecdsa_raw64(carrier_pub, hop_input, carrier_sig):
            raise ValueError("carrier ECDSA signature verification failed")
        records.append({"message_id": msg_id.hex(), "hop": hop, "battery": None if batt == 0xFF else batt})
    acks = []
    for _ in range(ack_count):
        if pos + 84 > len(raw):
            raise ValueError("truncated server ack")
        msg_id = raw[pos:pos + 16]
        ack_ts = struct.unpack(">I", raw[pos + 16:pos + 20])[0]
        sig = raw[pos + 20:pos + 84]
        pos += 84
        ack_input = ACK_DOMAIN + msg_id + struct.pack(">I", ack_ts)
        if not verify_ecdsa_raw64(server_pub, ack_input, sig):
            raise ValueError("server ACK ECDSA signature verification failed")
        acks.append({"message_id": msg_id.hex(), "acked_at": ack_ts})
    if pos != len(raw):
        raise ValueError(f"trailing bytes: {len(raw) - pos}")
    return {"records": records, "acks": acks}


def main() -> int:
    vec_path = Path(sys.argv[1]) if len(sys.argv) > 1 else Path("docs/golden/sync_vectors.json")
    data = json.loads(vec_path.read_text(encoding="utf-8"))
    server_pub = bytes.fromhex(data["keys"]["server_pub_x509_hex"])
    carrier_pub = bytes.fromhex(data["keys"]["carrier_a_pub_x509_hex"])

    passed = 0
    for v in data["vectors"]:
        raw = bytes.fromhex(v["hex"])
        try:
            if v["kind"] == "summary":
                res = decode_summary(raw, max_bytes=v.get("max_bytes", 1024))
                assert v["valid"], f"{v['id']} expected invalid but decoded"
                assert len(res["entries"]) == v["expected_entries"]
                assert len(res["acks"]) == v["expected_acks"]
            else:
                res = decode_transfer(raw, carrier_pub, server_pub, max_bytes=v.get("max_bytes", 4096))
                assert v["valid"], f"{v['id']} expected invalid but decoded"
                assert len(res["records"]) == v["expected_records"]
                assert len(res["acks"]) == v["expected_acks"]
                if "expected_record_msg_id" in v:
                    assert res["records"][0]["message_id"] == v["expected_record_msg_id"]
                if "expected_ack_msg_id" in v:
                    assert res["acks"][0]["message_id"] == v["expected_ack_msg_id"]
            passed += 1
        except ValueError as e:
            if not v["valid"]:
                passed += 1
            else:
                print(f"FAIL {v['id']}: {e}", file=sys.stderr)
                return 1
    print(f"PYTHON_SYNC_VERIFY_OK: {passed}/{len(data['vectors'])} vectors matched docs/SYNC_V1.md (0 diffs)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
