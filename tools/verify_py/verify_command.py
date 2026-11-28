#!/usr/bin/env python3
"""
Bagimsiz Python COMMAND_V1 dogrulayicisi (yalnizca docs/COMMAND_V1.md spesifikasyonundan yazildi).
docs/golden/command_vectors.json dosyasini dogrular.
"""
import json
import struct
import sys
from pathlib import Path
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.asymmetric.utils import encode_dss_signature

CERT_DOMAIN = b"CB_RESP_CERT_V1"
CMD_DOMAIN = b"CB_CMD_V1"
SCOPE_BITS = {1: 0x01, 2: 0x02, 3: 0x04, 4: 0x08}


def verify_raw64(pub_x509: bytes, data: bytes, raw64: bytes) -> bool:
    if len(raw64) != 64:
        return False
    pub = serialization.load_der_public_key(pub_x509)
    r = int.from_bytes(raw64[:32], "big")
    s = int.from_bytes(raw64[32:], "big")
    try:
        pub.verify(encode_dss_signature(r, s), data, ec.ECDSA(hashes.SHA256()))
        return True
    except Exception:
        return False


def verify_command_offline(cert_bytes: bytes, cmd_bytes: bytes, server_pub: bytes, max_age_sec: int = 300) -> str:
    if len(cert_bytes) < 22 + 32 + 64:
        return "BAD_CERT_LEN"
    if cert_bytes[0:2] != b"CR" or cert_bytes[2] != 1:
        return "BAD_CERT_HDR"
    resp_id = cert_bytes[3:11]
    scope_mask = cert_bytes[11]
    _, ttl, pub_len = struct.unpack(">IIH", cert_bytes[12:22])
    if ttl < 1 or ttl > 43200 or (scope_mask & ~0x0F) != 0 or scope_mask == 0:
        return "BAD_CERT_FIELDS"
    if len(cert_bytes) != 22 + pub_len + 64:
        return "BAD_CERT_SIZE"
    resp_pub = cert_bytes[22:22 + pub_len]
    server_sig = cert_bytes[22 + pub_len:]
    if not verify_raw64(server_pub, CERT_DOMAIN + cert_bytes[:22 + pub_len], server_sig):
        return "REJECTED_BAD_CERT_SIG"

    if len(cmd_bytes) != 90 or cmd_bytes[0:2] != b"CM" or cmd_bytes[2] != 1:
        return "BAD_CMD_HDR"
    cmd_type = cmd_bytes[3]
    if cmd_type not in SCOPE_BITS:
        return "BAD_CMD_TYPE"
    age_sec = struct.unpack(">H", cmd_bytes[16:18])[0]
    cmd_resp_id = cmd_bytes[18:26]
    cmd_sig = cmd_bytes[26:90]
    if cmd_resp_id != resp_id:
        return "REJECTED_RESPONDER_MISMATCH"
    if (scope_mask & SCOPE_BITS[cmd_type]) == 0:
        return "REJECTED_OUT_OF_SCOPE"
    if age_sec > max_age_sec or age_sec > ttl:
        return "REJECTED_EXPIRED_AGE"
    if not verify_raw64(resp_pub, CMD_DOMAIN + cmd_bytes[:26], cmd_sig):
        return "REJECTED_BAD_CMD_SIG"
    return "ACCEPTED"


def main() -> int:
    path = Path(sys.argv[1]) if len(sys.argv) > 1 else Path("docs/golden/command_vectors.json")
    data = json.loads(path.read_text(encoding="utf-8"))
    server_pub = bytes.fromhex(data["server_pub_x509_hex"])
    passed = 0
    for v in data["vectors"]:
        got = verify_command_offline(bytes.fromhex(v["cert_hex"]), bytes.fromhex(v["cmd_hex"]), server_pub)
        if got != v["expected"]:
            print(f"FAIL {v['id']}: expected={v['expected']} got={got}", file=sys.stderr)
            return 1
        passed += 1
    print(f"PYTHON_COMMAND_VERIFY_OK: {passed}/{len(data['vectors'])} vectors matched docs/COMMAND_V1.md (0 diffs)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
