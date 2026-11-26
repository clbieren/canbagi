#!/usr/bin/env python3
"""
CanBağı Protokol v1.1 — Bağımsız Python Çözücü ve Altın Vektör Doğrulayıcı.
KURAL (A4): Yalnızca docs/PROTOCOL_V1_1.md spesifikasyonuna göre yazılmıştır.
"""
import hashlib
import hmac
import json
import math
import struct
import sys
from pathlib import Path

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec, utils

MINI_LEN = 20
FULL_MIN_LEN = 129
FULL_MAX_LEN = 200
MINI_COORD_SENTINEL = 0x7FFFFF
FULL_COORD_SENTINEL = 0x7FFFFFFF
KNOWN_TLV_TYPES = {0x01, 0x02, 0x03, 0x04, 0x05}


class SpecError(Exception):
    pass


def read_int24_be(buf: bytes, offset: int) -> int:
    raw = (buf[offset] << 16) | (buf[offset + 1] << 8) | buf[offset + 2]
    return raw - 0x1000000 if (raw & 0x800000) else raw


def decode_accuracy_log(code: int):
    if code == 0xFF:
        return None
    val = int(round(10.0 ** ((4.0 * code) / 254.0)))
    return max(1, min(10000, val))


def decode_mini_beacon(data: bytes, device_key: bytes) -> dict:
    if len(data) != MINI_LEN:
        raise SpecError(f"Mini-Beacon must be {MINI_LEN} bytes, got {len(data)}")
    expected_tag = hmac.new(device_key, data[:16], hashlib.sha256).digest()[:4]
    if not hmac.compare_digest(expected_tag, data[16:20]):
        raise SpecError("Mini-Beacon HMAC mismatch")

    vf = data[0]
    version = (vf >> 4) & 0x0F
    if version != 1:
        raise SpecError(f"Unsupported version: {version}")
    flags = vf & 0x0F
    is_test = bool(flags & 0x01)
    has_loc = bool(flags & 0x02)
    is_coarse = bool(flags & 0x04)
    full_avail = bool(flags & 0x08)

    pb = data[1]
    people_raw = (pb >> 4) & 0x0F
    bat_raw = pb & 0x0F
    people = None if people_raw == 15 else people_raw
    battery = None if bat_raw == 15 else bat_raw * 7

    accuracy = decode_accuracy_log(data[2])
    kisa_id = data[3:7]
    seq = data[7]
    age_min = struct.unpack(">H", data[8:10])[0]
    lat_i24 = read_int24_be(data, 10)
    lon_i24 = read_int24_be(data, 13)

    if not has_loc:
        if lat_i24 != MINI_COORD_SENTINEL or lon_i24 != MINI_COORD_SENTINEL:
            raise SpecError("HAS_LOC=0 but coords not sentinel")
        lat, lon = None, None
    else:
        if lat_i24 == MINI_COORD_SENTINEL or lon_i24 == MINI_COORD_SENTINEL:
            raise SpecError("HAS_LOC=1 but coords are sentinel")
        lat = lat_i24 / 10000.0
        lon = lon_i24 / 10000.0
        if not (-90.0 <= lat <= 90.0 and -180.0 <= lon <= 180.0):
            raise SpecError("Coords out of range")

    return {
        "is_test": is_test,
        "people_count": people,
        "battery_percent": battery,
        "accuracy_meters": accuracy,
        "kisa_id_hex": kisa_id.hex(),
        "seq": seq,
        "age_minutes": age_min,
        "is_coarse": is_coarse,
        "full_packet_available": full_avail,
        "lat": lat,
        "lon": lon,
    }


def decode_full_packet(data: bytes, device_key: bytes, pub_x509: bytes) -> dict:
    if len(data) < FULL_MIN_LEN or len(data) > FULL_MAX_LEN:
        raise SpecError(f"FullPacket length out of bounds: {len(data)}")

    version = data[0]
    if version != 1:
        raise SpecError(f"Unsupported version: {version}")
    flags = data[1]
    if flags & 0xE0:
        raise SpecError("Reserved flag bits 5..7 must be 0")

    is_test = bool(flags & 0x01)
    has_loc = bool(flags & 0x02)
    is_coarse = bool(flags & 0x04)
    has_sealed = bool(flags & 0x08)
    has_tlv = bool(flags & 0x10)

    device_id = data[2:10]
    message_id = data[10:26]
    kisa_id = data[26:30]
    seq = data[30]
    age_min = struct.unpack(">H", data[31:33])[0]
    created_hint = struct.unpack(">q", data[33:41])[0]
    if created_hint < 0:
        raise SpecError("Negative created_epoch_sec_hint")

    bat_raw = data[41]
    if bat_raw == 0xFF:
        battery = None
    elif 0 <= bat_raw <= 100:
        battery = bat_raw
    else:
        raise SpecError(f"Invalid battery: {bat_raw}")

    lat_i32, lon_i32 = struct.unpack(">ii", data[42:50])
    if not has_loc:
        if lat_i32 != FULL_COORD_SENTINEL or lon_i32 != FULL_COORD_SENTINEL:
            raise SpecError("HAS_LOC=0 but coords not sentinel")
        lat, lon = None, None
    else:
        if lat_i32 == FULL_COORD_SENTINEL or lon_i32 == FULL_COORD_SENTINEL:
            raise SpecError("HAS_LOC=1 but coords are sentinel")
        lat = lat_i32 / 1e7
        lon = lon_i32 / 1e7
        if not (-90.0 <= lat <= 90.0 and -180.0 <= lon <= 180.0):
            raise SpecError("Coords out of range")

    acc_raw = struct.unpack(">H", data[50:52])[0]
    accuracy = None if acc_raw == 0xFFFF else acc_raw
    people_raw = data[52]
    people = None if people_raw == 0xFF else people_raw
    sealed_key_id = data[53]
    sealed_len = data[54]
    note_len = data[55]
    tlv_len = data[56]

    if len(data) != FULL_MIN_LEN + sealed_len + note_len + tlv_len:
        raise SpecError("Length mismatch with variable sections")
    if has_sealed != (sealed_len > 0):
        raise SpecError("HAS_SEALED flag mismatch")
    if sealed_len == 0 and sealed_key_id != 0:
        raise SpecError("sealed_key_id must be 0 when sealed_len==0")
    if has_tlv != (tlv_len > 0):
        raise SpecError("HAS_TLV flag mismatch")

    pos = 57
    sealed_bytes = data[pos : pos + sealed_len]
    pos += sealed_len
    note_bytes = data[pos : pos + note_len]
    pos += note_len
    tlv_bytes = data[pos : pos + tlv_len]
    pos += tlv_len

    # Parse TLVs (skip unknown, reject malformed)
    known_tlvs = []
    t_off = 0
    while t_off < len(tlv_bytes):
        if t_off + 2 > len(tlv_bytes):
            raise SpecError("Truncated TLV header")
        t_type = tlv_bytes[t_off]
        t_len = tlv_bytes[t_off + 1]
        v_start = t_off + 2
        v_end = v_start + t_len
        if v_end > len(tlv_bytes):
            raise SpecError("TLV length overflow")
        if t_type in KNOWN_TLV_TYPES:
            known_tlvs.append((t_type, tlv_bytes[v_start:v_end]))
        t_off = v_end

    hmac_tag = data[pos : pos + 8]
    raw_sig = data[pos + 8 : pos + 72]

    # Verify HMAC + kisa_id + device_id + ECDSA
    calc_hmac = hmac.new(device_key, data[:pos], hashlib.sha256).digest()[:8]
    if not hmac.compare_digest(calc_hmac, hmac_tag):
        raise SpecError("FullPacket HMAC mismatch")
    calc_kisa = hmac.new(device_key, message_id, hashlib.sha256).digest()[:4]
    if not hmac.compare_digest(calc_kisa, kisa_id):
        raise SpecError("kisa_id mismatch")
    calc_dev_id = hashlib.sha256(pub_x509).digest()[:8]
    if not hmac.compare_digest(calc_dev_id, device_id):
        raise SpecError("device_id mismatch")

    pub_key = serialization.load_der_public_key(pub_x509)
    r = int.from_bytes(raw_sig[:32], "big")
    s = int.from_bytes(raw_sig[32:], "big")
    der_sig = utils.encode_dss_signature(r, s)
    try:
        pub_key.verify(der_sig, data[: pos + 8], ec.ECDSA(hashes.SHA256()))
    except Exception as exc:
        raise SpecError(f"ECDSA verify failed: {exc}") from exc

    return {
        "is_test": is_test,
        "device_id_hex": device_id.hex(),
        "message_id_hex": message_id.hex(),
        "kisa_id_hex": kisa_id.hex(),
        "seq": seq,
        "age_minutes": age_min,
        "created_epoch_sec_hint": created_hint,
        "battery_percent": battery,
        "accuracy_meters": accuracy,
        "people_count": people,
        "is_coarse": is_coarse,
        "sealed_key_id": sealed_key_id,
        "sealed_len": len(sealed_bytes),
        "note": note_bytes.decode("utf-8"),
        "known_tlv_count": len(known_tlvs),
        "lat": lat,
        "lon": lon,
    }


PHY_NAMES = {0: "LE_1M", 1: "LE_2M", 2: "LE_CODED", 3: "UNKNOWN"}


def decode_sighting_record(data: bytes, pub_x509: bytes) -> dict:
    if len(data) < 86:
        raise SpecError(f"SightingRecord too short: {len(data)}")
    version = data[0]
    if version != 1:
        raise SpecError(f"Unsupported SightingRecord version: {version}")
    flags = data[1]
    if flags & 0xE0:
        raise SpecError("SightingRecord reserved bits 5..7 must be 0")
    is_test = bool(flags & 0x01)
    has_msg_id = bool(flags & 0x02)
    has_loc = bool(flags & 0x04)
    phy = PHY_NAMES[(flags >> 3) & 0x03]

    target_len = 16 if has_msg_id else 5
    loc_len = 12 if has_loc else 0
    canonical_len = 16 + target_len + loc_len
    if len(data) != canonical_len + 65:
        raise SpecError(f"SightingRecord length mismatch: exp={canonical_len + 65}, got={len(data)}")

    observer_dev_id = data[2:10]
    pos = 10 + target_len
    rssi_avg, rssi_max = struct.unpack(">bb", data[pos : pos + 2])
    if not (-127 <= rssi_avg <= 0 and -127 <= rssi_max <= 0 and rssi_avg <= rssi_max):
        raise SpecError("Invalid RSSI range")
    sample_count, age_min = struct.unpack(">HH", data[pos + 2 : pos + 6])
    if sample_count < 1:
        raise SpecError("sample_count must be >= 1")
    pos += 6
    if has_loc:
        lat_e6, lon_e6, _acc, _fix_age = struct.unpack(">iiHH", data[pos : pos + 12])
        lat, lon = lat_e6 / 1e6, lon_e6 / 1e6
        if not (-90.0 <= lat <= 90.0 and -180.0 <= lon <= 180.0):
            raise SpecError("Observer coords out of range")
        pos += 12

    raw_sig = data[pos : pos + 64]
    hop_count = data[pos + 64]

    calc_dev_id = hashlib.sha256(pub_x509).digest()[:8]
    if not hmac.compare_digest(calc_dev_id, observer_dev_id):
        raise SpecError("observer_device_id mismatch")

    pub_key = serialization.load_der_public_key(pub_x509)
    r = int.from_bytes(raw_sig[:32], "big")
    s = int.from_bytes(raw_sig[32:], "big")
    der_sig = utils.encode_dss_signature(r, s)
    try:
        pub_key.verify(der_sig, data[:canonical_len], ec.ECDSA(hashes.SHA256()))
    except Exception as exc:
        raise SpecError(f"SightingRecord ECDSA verify failed: {exc}") from exc

    return {
        "is_test": is_test,
        "observer_device_id_hex": observer_dev_id.hex(),
        "rssi_avg_dbm": rssi_avg,
        "rssi_max_dbm": rssi_max,
        "rssi_sample_count": sample_count,
        "phy": phy,
        "observation_age_minutes": age_min,
        "carrier_hop_count": hop_count,
    }


def main():
    path = Path(sys.argv[1]) if len(sys.argv) > 1 else Path("docs/golden/golden_vectors.json")
    doc = json.loads(path.read_text(encoding="utf-8"))
    keys = doc["test_only_keys"]
    device_key = bytes.fromhex(keys["device_key_hex"])
    pub_x509 = bytes.fromhex(keys["ecdsa_p256_public_key_x509_hex"])

    passed = 0
    failed = 0
    for vec in doc["vectors"]:
        vid = vec["id"]
        kind = vec["kind"]
        valid = vec["valid"]
        raw = bytes.fromhex(vec["hex"])
        try:
            if kind == "mini_beacon":
                got = decode_mini_beacon(raw, device_key)
            elif kind == "full_packet":
                got = decode_full_packet(raw, device_key, pub_x509)
            elif kind == "sighting_record":
                got = decode_sighting_record(raw, pub_x509)
            else:
                raise SpecError(f"Unknown kind: {kind}")

            if not valid:
                print(f"FAIL {vid}: expected INVALID but Python decoded OK")
                failed += 1
                continue

            exp = vec["expected"]
            for k, ev in exp.items():
                gv = got[k]
                if isinstance(ev, float) and gv is not None:
                    if abs(gv - ev) > 0.00015:
                        raise AssertionError(f"{k}: exp={ev} got={gv}")
                elif gv != ev:
                    raise AssertionError(f"{k}: exp={ev!r} got={gv!r}")
            passed += 1
        except SpecError as err:
            if not valid:
                passed += 1
            else:
                print(f"FAIL {vid}: expected VALID but got SpecError: {err}")
                failed += 1
        except Exception as err:
            print(f"FAIL {vid}: mismatch: {err}")
            failed += 1

    print(f"PYTHON_VERIFY_SUMMARY: passed={passed} failed={failed} total={passed + failed}")
    sys.exit(0 if failed == 0 else 1)


if __name__ == "__main__":
    main()
