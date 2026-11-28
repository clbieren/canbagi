"""
CanBagi Faz 4 B3 — Sentetik Veri Uretici (/tools/seed/seed_synthetic.py).
GERCEK /v1/devices/register ve /v1/uploads (gzip) API'sine imzali Protokol v1.1 TEST paketleri gonderir.
Gercek konum veya kisisel veri YOKTUR; Ankara disi kurgusal sabit sentetik koordinat kumesi (38.50N, 35.50E) kullanilir.

Senaryolar (8/8):
  1) Tek cihaz (yuksek guven, 2 bagimsiz gozlemci)
  2) 3 cihazli ayni enkaz (kumeleme: device_count=3, people_count=6)
  3) Bayat kayit (age_minutes=90)
  4) Otomatik tetik (is_auto_triggered=true)
  5) Tutarsiz gozlemci (>250 m uzakta)
  6) Kayitsiz cihaz (TLV 0x05 ile)
  7) Cozulmemis beacon-only zayif sinyal (2 bagimsiz gozlemci -> "Dogrulanmamis Sinyal" adayi)
  8) Tombstone ile kapanis (seq=1, TOMBSTONE:SAFE)
"""

import base64
import gzip
import hashlib
import hmac
import json
import os
import struct
import sys
import urllib.request

from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.asymmetric.utils import decode_dss_signature
from cryptography.hazmat.primitives.serialization import Encoding, PublicFormat


def gen_device():
    priv = ec.generate_private_key(ec.SECP256R1())
    pub = priv.public_key()
    spki = pub.public_bytes(Encoding.DER, PublicFormat.SubjectPublicKeyInfo)
    comp = pub.public_bytes(Encoding.X962, PublicFormat.CompressedPoint)
    dev_id_spki = hashlib.sha256(spki).digest()[:8]
    return priv, spki, comp, dev_id_spki


def sign_raw64(priv, data: bytes) -> bytes:
    der = priv.sign(data, ec.ECDSA(hashes.SHA256()))
    r, s = decode_dss_signature(der)
    return r.to_bytes(32, "big") + s.to_bytes(32, "big")


def encode_full_packet(
    priv,
    dev_id: bytes,
    k_cihaz: bytes,
    msg_id: bytes,
    seq: int,
    age_min: int,
    battery: int,
    lat: float | None,
    lon: float | None,
    acc: int | None,
    people: int | None,
    note: str = "",
    tlvs: list[tuple[int, bytes]] | None = None,
) -> bytes:
    kisa_id = hmac.new(k_cihaz, msg_id, hashlib.sha256).digest()[:4]
    note_b = note.encode("utf-8")
    tlv_b = b"".join(bytes([t, len(v)]) + v for t, v in (tlvs or []))
    flags = 0x01  # FLAG_IS_TEST
    if lat is not None and lon is not None:
        flags |= 0x02
    if tlv_b:
        flags |= 0x10

    lat_e7 = int(round(lat * 1e7)) if lat is not None else 0x7FFFFFFF
    lon_e7 = int(round(lon * 1e7)) if lon is not None else 0x7FFFFFFF
    acc_v = acc if acc is not None else 0xFFFF
    ppl_v = people if people is not None else 0xFF

    header = bytearray()
    header.append(1)  # version
    header.append(flags)
    header.extend(dev_id)
    header.extend(msg_id)
    header.extend(kisa_id)
    header.append(seq & 0xFF)
    header.extend(struct.pack(">H", age_min))
    header.extend(struct.pack(">Q", 1760000000))
    header.append(battery & 0xFF)
    header.extend(struct.pack(">ii", lat_e7, lon_e7))
    header.extend(struct.pack(">H", acc_v))
    header.append(ppl_v & 0xFF)
    header.append(0)  # sealed_key_id
    header.append(0)  # sealed_len
    header.append(len(note_b))
    header.append(len(tlv_b))
    header.extend(note_b)
    header.extend(tlv_b)

    mac8 = hmac.new(k_cihaz, bytes(header), hashlib.sha256).digest()[:8]
    signed_part = bytes(header) + mac8
    sig64 = sign_raw64(priv, signed_part)
    return signed_part + sig64


def encode_sighting(
    obs_priv,
    obs_dev_id: bytes,
    target_msg_id: bytes | None = None,
    target_kisa_seq: tuple[bytes, int] | None = None,
    obs_lat: float | None = None,
    obs_lon: float | None = None,
    age_min: int = 1,
    rssi_avg: int = -70,
    rssi_max: int = -65,
    sample_count: int = 3,
) -> bytes:
    flags = 0x01  # FLAG_IS_TEST
    if target_msg_id is not None:
        flags |= 0x02  # BY_MESSAGE_ID
    if obs_lat is not None and obs_lon is not None:
        flags |= 0x04  # HAS_OBSERVER_LOCATION

    body = bytearray()
    body.append(1)
    body.append(flags)
    body.extend(obs_dev_id)
    if target_msg_id is not None:
        body.extend(target_msg_id)
    else:
        assert target_kisa_seq is not None
        body.extend(target_kisa_seq[0])
        body.append(target_kisa_seq[1] & 0xFF)
    body.extend(struct.pack(">bbHH", rssi_avg, rssi_max, sample_count, age_min))
    if obs_lat is not None and obs_lon is not None:
        body.extend(struct.pack(">iiHH", int(round(obs_lat * 1e6)), int(round(obs_lon * 1e6)), 15, 2))
    sig64 = sign_raw64(obs_priv, bytes(body))
    return bytes(body) + sig64 + bytes([0])  # carrier_hop_count=0


def post_json(url: str, payload: dict, use_gzip: bool = False) -> dict:
    raw = json.dumps(payload).encode("utf-8")
    headers = {"Content-Type": "application/json"}
    if use_gzip:
        raw = gzip.compress(raw)
        headers["Content-Encoding"] = "gzip"
    req = urllib.request.Request(url, data=raw, method="POST", headers=headers)
    with urllib.request.urlopen(req, timeout=15) as resp:
        return json.loads(resp.read().decode("utf-8"))


def register_device(base_url: str, comp: bytes, dev_id_spki: bytes) -> bytes:
    resp = post_json(
        f"{base_url}/v1/devices/register",
        {
            "public_key_b64": base64.b64encode(comp).decode("ascii"),
            "device_id_hex": dev_id_spki.hex(),
            "platform": "android",
            "app_version": "0.4.0-seed",
        },
    )
    return base64.b64decode(resp["k_cihaz_b64"])


def main():
    base_url = sys.argv[1] if len(sys.argv) > 1 else os.environ.get("CANBAGI_API_URL", "http://127.0.0.1:8080")
    records = []

    # 2 bagimsiz gozlemci + 3. gozlemci kaydet
    obs1_priv, _, obs1_comp, obs1_id = gen_device()
    obs2_priv, _, obs2_comp, obs2_id = gen_device()
    obs3_priv, _, obs3_comp, obs3_id = gen_device()
    register_device(base_url, obs1_comp, obs1_id)
    register_device(base_url, obs2_comp, obs2_id)
    register_device(base_url, obs3_comp, obs3_id)

    # 1) AÇIK #1 — YÜKSEK güven: 3 cihazlı aynı enkaz (6 kişi, 3 bağımsız gözlemci, en düşük pil %18)
    # Faz 4.2 A5: Farklı gözlemciler farklı cihazları, aralıklı dakikalarda ve farklı RSSI (-62..-88 dBm) ile duyar
    m_high_list = []
    for idx, (dlat, dlon, ppl, bat) in enumerate([(0.0, 0.0, 2, 18), (0.00008, 0.00008, 3, 45), (0.00012, 0.00004, 1, 61)]):
        px, _, cx, idx_id = gen_device()
        kx = register_device(base_url, cx, idx_id)
        mx = os.urandom(16)
        m_high_list.append(mx)
        records.append({"kind": "full_packet", "payload_b64": base64.b64encode(encode_full_packet(px, idx_id, kx, mx, 0, 5 + idx * 2, bat, 38.5000 + dlat, 35.5000 + dlon, 35, ppl, f"TEST-ENKAZ-{idx}")).decode()})
    # Cihaz 0: 3 bağımsız gözlemci (farklı zaman & RSSI) -> Yüksek güven; Cihaz 1: 1 gözlemci (farklı zaman & RSSI)
    records.append({"kind": "sighting", "payload_b64": base64.b64encode(encode_sighting(obs1_priv, obs1_id, target_msg_id=m_high_list[0], obs_lat=38.5001, obs_lon=35.5001, age_min=2, rssi_avg=-64, rssi_max=-62, sample_count=5)).decode()})
    records.append({"kind": "sighting", "payload_b64": base64.b64encode(encode_sighting(obs2_priv, obs2_id, target_msg_id=m_high_list[0], obs_lat=38.5002, obs_lon=35.5001, age_min=6, rssi_avg=-76, rssi_max=-71, sample_count=4)).decode()})
    records.append({"kind": "sighting", "payload_b64": base64.b64encode(encode_sighting(obs3_priv, obs3_id, target_msg_id=m_high_list[0], obs_lat=38.5000, obs_lon=35.5002, age_min=11, rssi_avg=-85, rssi_max=-81, sample_count=2)).decode()})
    records.append({"kind": "sighting", "payload_b64": base64.b64encode(encode_sighting(obs2_priv, obs2_id, target_msg_id=m_high_list[1], obs_lat=38.5001, obs_lon=35.5002, age_min=4, rssi_avg=-72, rssi_max=-68, sample_count=3)).decode()})

    # 2) AÇIK #2 — ORTA güven (tek cihaz + YALNIZCA 1 gözlemci, 2 kişi, pil %72)
    p1, _, c1, id1 = gen_device()
    k1 = register_device(base_url, c1, id1)
    m1 = os.urandom(16)
    records.append({"kind": "full_packet", "payload_b64": base64.b64encode(encode_full_packet(p1, id1, k1, m1, 0, 4, 72, 38.5150, 35.5150, 25, 2, "TEST-ORTA-1")).decode()})
    records.append({"kind": "sighting", "payload_b64": base64.b64encode(encode_sighting(obs1_priv, obs1_id, target_msg_id=m1, obs_lat=38.5151, obs_lon=35.5151, age_min=3, rssi_avg=-68, rssi_max=-63, sample_count=4)).decode()})

    # 3) AÇIK #3 — ORTA güven (2 cihazlı küme + 1 gözlemci, 4 kişi, en düşük pil %34)
    m_mid2 = None
    for idx, (dlat, dlon, ppl, bat) in enumerate([(0.0, 0.0, 2, 34), (0.00009, 0.00005, 2, 58)]):
        px, _, cx, idx_id = gen_device()
        kx = register_device(base_url, cx, idx_id)
        mx = os.urandom(16)
        if idx == 0:
            m_mid2 = mx
        records.append({"kind": "full_packet", "payload_b64": base64.b64encode(encode_full_packet(px, idx_id, kx, mx, 0, 8, bat, 38.5280 + dlat, 35.5220 + dlon, 30, ppl, f"TEST-ORTA-2-{idx}")).decode()})
    assert m_mid2 is not None
    records.append({"kind": "sighting", "payload_b64": base64.b64encode(encode_sighting(obs2_priv, obs2_id, target_msg_id=m_mid2, obs_lat=38.5281, obs_lon=35.5221, age_min=7, rssi_avg=-82, rssi_max=-78, sample_count=2)).decode()})

    # 4) AÇIK #4 — DÜŞÜK güven + BAYAT kayıt (age=90 dk, pil %30)
    p3, _, c3, id3 = gen_device()
    k3 = register_device(base_url, c3, id3)
    records.append({"kind": "full_packet", "payload_b64": base64.b64encode(encode_full_packet(p3, id3, k3, os.urandom(16), 0, 90, 30, 38.5400, 35.5100, 45, 1, "TEST-BAYAT")).decode()})

    # 5) AÇIK #5 — DÜŞÜK güven + OTOMATİK TETİK (is_auto_triggered=true, pil %55)
    p4, _, c4, id4 = gen_device()
    k4 = register_device(base_url, c4, id4)
    records.append({"kind": "full_packet", "payload_b64": base64.b64encode(encode_full_packet(p4, id4, k4, os.urandom(16), 0, 6, 55, 38.5500, 35.5300, 35, 1, "TEST-AUTO")).decode(), "is_auto_triggered": True})

    # 6) AÇIK #6 — DOĞRULANMAMIŞ (kayıtsız cihaz TLV 0x05 ile, 1 kişi, pil %50)
    p6, _, c6, id6 = gen_device()
    local_k6 = os.urandom(32)
    records.append({"kind": "full_packet", "payload_b64": base64.b64encode(encode_full_packet(p6, id6, local_k6, os.urandom(16), 0, 3, 50, 38.5620, 35.5420, 40, 1, "TEST-KAYITSIZ", tlvs=[(0x05, c6)])).decode()})

    # 7) Çözülmemiş beacon-only zayıf sinyal (2 bağımsız gözlemci -> "Doğrulanmamış Sinyal" sekmesi)
    unv_kisa = b"\xde\xad\xbe\xef"
    records.append({"kind": "sighting", "payload_b64": base64.b64encode(encode_sighting(obs1_priv, obs1_id, target_kisa_seq=(unv_kisa, 1), obs_lat=38.5100, obs_lon=35.5100)).decode()})
    records.append({"kind": "sighting", "payload_b64": base64.b64encode(encode_sighting(obs2_priv, obs2_id, target_kisa_seq=(unv_kisa, 1), obs_lat=38.5102, obs_lon=35.5101)).decode()})

    # 8) KAPALI #1 & #2 — Tombstone ile kapanan 2 olay (anlamlı pil/kişi değerleriyle)
    for idx, (lat, lon, ppl, bat_open, bat_close) in enumerate([(38.5750, 35.5550, 1, 41, 39), (38.5820, 35.5620, 2, 64, 62)]):
        p8, _, c8, id8 = gen_device()
        k8 = register_device(base_url, c8, id8)
        m8 = os.urandom(16)
        records.append({"kind": "full_packet", "payload_b64": base64.b64encode(encode_full_packet(p8, id8, k8, m8, 0, 12, bat_open, lat, lon, 25, ppl, f"TEST-ACIK-{idx}")).decode()})
        records.append({"kind": "full_packet", "payload_b64": base64.b64encode(encode_full_packet(p8, id8, k8, m8, 1, 1, bat_close, None, None, None, None, "TOMBSTONE:SAFE")).decode()})

    res = post_json(f"{base_url}/v1/uploads", {"records": records}, use_gzip=True)
    accepted = sum(1 for r in res["results"] if r["status"] == "accepted")
    rejected = sum(1 for r in res["results"] if r["status"] == "rejected")
    print(f"SEED_SUMMARY: sent={len(records)} accepted={accepted} rejected={rejected}")
    if rejected > 0:
        print("REJECTED:", [r for r in res["results"] if r["status"] == "rejected"])
        sys.exit(1)


if __name__ == "__main__":
    main()
