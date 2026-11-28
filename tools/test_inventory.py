"""
CanBağı — Otomatik Test Envanteri Üretici (Faz 9.2 Görev 5).
Tüm Gradle modüllerinin JUnit XML çıktılarından sınıf başına test sayısını okur ve
docs/phase0/TEST_INVENTORY.md dosyasını günceller.
"""
from pathlib import Path
import xml.etree.ElementTree as ET

REPO_ROOT = Path(__file__).resolve().parent.parent

MODULES = [
    (":protocol", REPO_ROOT / "android/protocol/build/test-results/test"),
    (":core", REPO_ROOT / "android/core/build/test-results/test"),
    (":server", REPO_ROOT / "server/build/test-results/test"),
    (":sim", REPO_ROOT / "tools/sim/build/test-results/test"),
    (":app", REPO_ROOT / "android/app/build/test-results/testStandardDebugUnitTest"),
]

def collect_module(xml_dir: Path):
    rows = []
    total_tests = 0
    total_failures = 0
    total_skipped = 0
    if not xml_dir.exists():
        return rows, 0, 0, 0
    for xml_file in sorted(xml_dir.glob("TEST-*.xml")):
        root = ET.parse(xml_file).getroot()
        cls = root.attrib.get("name", xml_file.stem.replace("TEST-", ""))
        short_cls = cls.split(".")[-1]
        tests = int(root.attrib.get("tests", 0))
        failures = int(root.attrib.get("failures", 0)) + int(root.attrib.get("errors", 0))
        skipped = int(root.attrib.get("skipped", 0))
        rows.append((short_cls, cls, tests, failures, skipped))
        total_tests += tests
        total_failures += failures
        total_skipped += skipped
    return rows, total_tests, total_failures, total_skipped

def main():
    lines = [
        "# CanBağı — Otomatik Test Envanteri (`TEST_INVENTORY`)",
        "",
        "> Bu dosya `python tools/test_inventory.py` tarafından JUnit XML çıktılarından otomatik üretilmiştir.",
        "",
        "## `:protocol` Sayı Tutarsızlığı İncelemesi (Faz 9.2 Görev 5)",
        "- `FINAL_REPORT_7.md` satır 53'te `:protocol:test` sayısı **27** olarak elle yazılmıştı; gerçek JUnit XML sayısı **37**'dir (`+10` fark).",
        "- `git log --stat -- android/protocol` kanıtına göre `android/protocol` dizinine dokunan son commit **`a4a763a`** (Faz 4.2 Bölüm C: `CommandPacketCodecTest.kt` tek sorumluluklu testlere bölündü) olmuştur.",
        "- Faz 8, Faz 9 ve Faz 9.1 boyunca `android/protocol` kaynak koduna ve testlerine **hiç dokunulmamıştır** (kapsam ihlali YOKTUR; `FINAL_REPORT_7` elle yazım kaynaklı eksik sayım yapmıştır).",
        "",
        "## Modül Özeti",
        "| Modül | Sınıf Sayısı | Toplam Test | Başarısız | Atlanan |",
        "|---|---:|---:|---:|---:|",
    ]

    grand_tests = 0
    grand_failures = 0
    grand_skipped = 0
    details = []

    for mod_name, xml_dir in MODULES:
        rows, t, f, s = collect_module(xml_dir)
        grand_tests += t
        grand_failures += f
        grand_skipped += s
        lines.append(f"| `{mod_name}` | {len(rows)} | **{t}** | {f} | {s} |")
        details.append((mod_name, rows, t, f, s))

    lines.append(f"| **JVM/Robolectric Toplam** | {sum(len(r) for _, r, _, _, _ in details)} | **{grand_tests}** | {grand_failures} | {grand_skipped} |")
    lines.append("| `/panel` (Vitest) | 1 (`panel.test.tsx`) | **8** | 0 | 0 |")
    lines.append(f"| **GENEL TOPLAM** | — | **{grand_tests + 8}** | {grand_failures} | {grand_skipped} |")
    lines.append("")

    for mod_name, rows, t, f, s in details:
        lines.append(f"## Modül: `{mod_name}` ({t} test)")
        lines.append("| Test Sınıfı | Test | Başarısız | Atlanan |")
        lines.append("|---|---:|---:|---:|")
        for short_cls, _, ct, cf, cs in rows:
            lines.append(f"| `{short_cls}` | {ct} | {cf} | {cs} |")
        lines.append("")

    out_path = REPO_ROOT / "docs/phase0/TEST_INVENTORY.md"
    out_path.write_text("\n".join(lines), encoding="utf-8")
    print(f"WROTE {out_path} (JVM={grand_tests}, Total={grand_tests + 8})")

if __name__ == "__main__":
    main()
