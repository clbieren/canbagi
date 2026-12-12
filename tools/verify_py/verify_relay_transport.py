"""
CanBagi Faz 14 G1 — Bagimsiz Python Relay Tasima Parcalama Dogrulayicisi.
YALNIZCA docs/RELAY_ANDROID.md bolum 1.2 sozlesmesine dayanarak yazilmistir.
docs/golden/relay_transport_vectors.json icindeki tum vektorleri (>=20) 0 farkla dogrular.
"""

import json
import sys
from pathlib import Path

MAGIC = b"CR"
VERSION = 0x01
FLAGS_ZERO = 0x00
HEADER_BYTES = 8
MAX_CHUNK_BYTES = 244
MAX_TOTAL_CHUNKS = 64
MAX_REASSEMBLED_BYTES = 4096


class RelayTransportError(ValueError):
    pass


def parse_chunk_header(chunk: bytes):
    if len(chunk) < HEADER_BYTES + 1 or len(chunk) > MAX_CHUNK_BYTES:
        raise RelayTransportError(f"bad chunk length: {len(chunk)}")
    if chunk[0:2] != MAGIC:
        raise RelayTransportError("bad magic")
    if chunk[2] != VERSION:
        raise RelayTransportError("bad version")
    if chunk[3] != FLAGS_ZERO:
        raise RelayTransportError("non-zero reserved flags")
    session_id = int.from_bytes(chunk[4:6], "big")
    if session_id == 0:
        raise RelayTransportError("zero session_id")
    chunk_index = chunk[6]
    total_chunks = chunk[7]
    if total_chunks < 1 or total_chunks > MAX_TOTAL_CHUNKS:
        raise RelayTransportError("bad total_chunks")
    if chunk_index >= total_chunks:
        raise RelayTransportError("chunk_index >= total_chunks")
    return session_id, chunk_index, total_chunks, chunk[HEADER_BYTES:]


def reassemble(chunks_hex: list[str]) -> bytes:
    if not chunks_hex:
        raise RelayTransportError("empty chunk list")
    session_id = None
    total_chunks = None
    expected_idx = 0
    buf = bytearray()
    for ch_hex in chunks_hex:
        raw = bytes.fromhex(ch_hex)
        sid, idx, tot, payload = parse_chunk_header(raw)
        if session_id is None:
            if idx != 0:
                raise RelayTransportError("first chunk must have index 0")
            session_id = sid
            total_chunks = tot
        else:
            if sid != session_id or tot != total_chunks:
                raise RelayTransportError("session or total_chunks mismatch")
            if idx != expected_idx:
                raise RelayTransportError(f"out-of-order chunk: expected {expected_idx}, got {idx}")
        if len(buf) + len(payload) > MAX_REASSEMBLED_BYTES:
            raise RelayTransportError("reassembled payload exceeds 4096 B")
        buf.extend(payload)
        expected_idx += 1
    if expected_idx != total_chunks:
        raise RelayTransportError("incomplete chunk sequence")
    return bytes(buf)


def main() -> int:
    root = Path(__file__).resolve().parents[2]
    vec_file = root / "docs" / "golden" / "relay_transport_vectors.json"
    data = json.loads(vec_file.read_text(encoding="utf-8"))
    vectors = data["vectors"]
    assert len(vectors) >= 20, f"expected >=20 vectors, got {len(vectors)}"
    invalid_count = sum(1 for v in vectors if not v["valid"])
    assert invalid_count >= 8, f"expected >=8 invalid vectors, got {invalid_count}"

    passed = 0
    failed = 0
    for v in vectors:
        vid = v["id"]
        expect_valid = v["valid"]
        chunks_hex = v["chunks_hex"]
        try:
            assembled = reassemble(chunks_hex)
            if not expect_valid:
                print(f"FAIL {vid}: expected invalid but reassembled {len(assembled)} B")
                failed += 1
            else:
                expected = bytes.fromhex(v["expected_payload_hex"])
                if assembled != expected:
                    print(f"FAIL {vid}: payload mismatch")
                    failed += 1
                else:
                    passed += 1
        except RelayTransportError:
            if expect_valid:
                print(f"FAIL {vid}: expected valid but rejected")
                failed += 1
            else:
                passed += 1

    print(f"RELAY_TRANSPORT_PY_VERIFY: passed={passed} failed={failed} total={len(vectors)} invalid={invalid_count}")
    return 0 if failed == 0 else 1


if __name__ == "__main__":
    sys.exit(main())
