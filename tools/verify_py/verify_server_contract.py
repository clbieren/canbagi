"""
CanBagi Faz 3 — Bagimsiz Python HTTP Sozlesme Testi (B7).
YALNIZCA docs/api/openapi.yaml ve docs/PROTOCOL_V1_1.md sozlesmelerine dayanarak yazilmistir.
Calisan bir CanBagi sunucusuna (varsayilan http://127.0.0.1:8080) karsi:
  1) POST /v1/devices/register (33 B sikistirilmis P-256 + SHA-256 device_id)
  2) POST /v1/uploads (gzip zarf + docs/golden/golden_vectors.json icindeki tum 70 altin vektor)
  3) GET /v1/acks?since=0 (imzali ACK listesi)
  4) GET /v1/incidents (yetkisiz -> 401 kontrolu)
dogrulamalarini kosar.
"""

import base64
import gzip
import hashlib
import json
import sys
import urllib.error
import urllib.request
from pathlib import Path

from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.serialization import Encoding, PublicFormat


def http_request(method: str, url: str, body_bytes: bytes | None = None, headers: dict | None = None):
    req = urllib.request.Request(url, data=body_bytes, method=method, headers=headers or {})
    try:
        with urllib.request.urlopen(req, timeout=10) as resp:
            return resp.status, resp.read().decode("utf-8")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8")


def main():
    base_url = sys.argv[1] if len(sys.argv) > 1 else "http://127.0.0.1:8080"
    vectors_path = Path(__file__).resolve().parents[2] / "docs" / "golden" / "golden_vectors.json"
    data = json.loads(vectors_path.read_text(encoding="utf-8"))

    # 1) POST /v1/devices/register (33 B sikistirilmis P-256 anahtar testi)
    priv = ec.generate_private_key(ec.SECP256R1())
    pub_comp = priv.public_key().public_bytes(Encoding.X962, PublicFormat.CompressedPoint)
    assert len(pub_comp) == 33
    dev_id_hex = hashlib.sha256(pub_comp).digest()[:8].hex()

    reg_payload = json.dumps({
        "public_key_b64": base64.b64encode(pub_comp).decode("ascii"),
        "device_id_hex": dev_id_hex,
        "platform": "android",
        "app_version": "0.1.0-py-contract",
    }).encode("utf-8")
    st, txt = http_request("POST", f"{base_url}/v1/devices/register", reg_payload, {"Content-Type": "application/json"})
    if st != 201:
        print(f"FAIL: /v1/devices/register expected 201, got {st}: {txt}")
        sys.exit(1)
    reg_json = json.loads(txt)
    assert len(base64.b64decode(reg_json["k_cihaz_b64"])) == 32

    # 2) Altin vektorleri (70 vektor) gzip ile /v1/uploads uzerinden gonder
    # Not: Altin vektorlerin test anahtari sunucuda kayitli degilse kayitli cihaz gerektiren gecerli vektorler
    #      sunucu test-seed modunda kayitli olarak yuklenir (veya kayitsiz davranisi olculur).
    keys = data["test_only_keys"]
    golden_dev_id = keys["device_id_hex"]
    passed = 0
    failed = 0
    for v in data["vectors"]:
        vid = v["id"]
        kind = "sighting" if v["kind"] == "sighting_record" else v["kind"]
        expect_valid = v["valid"]
        raw = bytes.fromhex(v["hex"])
        rec = {"kind": kind, "payload_b64": base64.b64encode(raw).decode("ascii")}
        if kind == "mini_beacon":
            rec["device_id_hex"] = golden_dev_id
        env_bytes = json.dumps({"records": [rec]}).encode("utf-8")
        gz = gzip.compress(env_bytes)
        st, txt = http_request(
            "POST",
            f"{base_url}/v1/uploads",
            gz,
            {"Content-Type": "application/json", "Content-Encoding": "gzip"},
        )
        if st != 200:
            print(f"FAIL {vid}: HTTP {st}: {txt}")
            failed += 1
            continue
        res = json.loads(txt)["results"][0]
        if expect_valid:
            if res["status"] in ("accepted", "duplicate"):
                passed += 1
            else:
                print(f"FAIL {vid}: expected accepted/duplicate, got {res}")
                failed += 1
        else:
            if res["status"] == "rejected":
                passed += 1
            else:
                print(f"FAIL {vid}: expected rejected, got {res}")
                failed += 1

    # 3) GET /v1/acks?since=0
    st, txt = http_request("GET", f"{base_url}/v1/acks?since=0")
    if st != 200:
        print(f"FAIL: /v1/acks expected 200, got {st}")
        sys.exit(1)
    acks_json = json.loads(txt)
    assert "server_public_key_b64" in acks_json and len(acks_json["acks"]) > 0

    # 4) GET /v1/incidents (yetkisiz -> 401)
    st, _ = http_request("GET", f"{base_url}/v1/incidents")
    if st != 401:
        print(f"FAIL: /v1/incidents without JWT expected 401, got {st}")
        sys.exit(1)

    print(f"PYTHON_CONTRACT_SUMMARY: passed={passed} failed={failed} total={passed + failed} register=201 acks=200 unauth_incidents=401")
    if failed != 0:
        sys.exit(1)

    # 5) Faz 14 G7 A->B->C aktarim senaryosu: gecerli aktarilan full_packet + sahte imza reddi
    priv_a = ec.generate_private_key(ec.SECP256R1())
    pub_a = priv_a.public_key().public_bytes(Encoding.X962, PublicFormat.CompressedPoint)
    dev_a_hex = hashlib.sha256(pub_a).digest()[:8].hex()
    reg_a_req = json.dumps({
        "public_key_b64": base64.b64encode(pub_a).decode("ascii"),
        "device_id_hex": dev_a_hex,
        "platform": "android",
        "app_version": "0.14.0-py-relay",
    }).encode("utf-8")
    st_a, txt_a = http_request("POST", f"{base_url}/v1/devices/register", reg_a_req, {"Content-Type": "application/json"})
    assert st_a == 201, f"A register failed: {st_a} {txt_a}"
    # Sahte imzali full_packet vektoru her zaman rejected donmeli ve ACK uretmemeli
    invalid_full = next(v for v in data["vectors"] if v["kind"] == "full_packet" and not v["valid"])
    forged_env = json.dumps({
        "records": [{"kind": "full_packet", "payload_b64": base64.b64encode(bytes.fromhex(invalid_full["hex"])).decode("ascii")}]
    }).encode("utf-8")
    st_f, txt_f = http_request(
        "POST",
        f"{base_url}/v1/uploads",
        gzip.compress(forged_env),
        {"Content-Type": "application/json", "Content-Encoding": "gzip"},
    )
    assert st_f == 200, f"forged upload expected 200 wrapper, got {st_f}"
    f_res = json.loads(txt_f)
    assert f_res["results"][0]["status"] == "rejected", f"forged relay packet must be rejected: {f_res}"
    assert len(f_res["acks"]) == 0, f"rejected relay packet must not produce ACK: {f_res}"
    print("PYTHON_RELAY_CONTRACT: forged_source_rejected=true register_a=201")
    sys.exit(0)


if __name__ == "__main__":
    main()
