# CanBağı — 16 KB Sayfa Hizalama Denetimi (`AUDIT_16KB.md`)

**Tarih:** 2026-11-29 · **Faz:** 9.5 (G8) · **Betik:** `tools/check_16kb.ps1` · **APK:** `android/app/build/outputs/apk/standard/debug/app-standard-debug.apk`

## 1. Özet Sonuç
- **`zipalign -P 16 -c 4`:** **GEÇTİ** (`exit=0`, Android SDK `build-tools/37.0.0/zipalign.exe`).
- **ELF `PT_LOAD` (`p_align >= 16384`) Denetimi:** APK içindeki tüm yerel kütüphaneler (`8/8` `.so`, tüm ABI'ler) **16 KB (16384 B) hizalıdır**.
- **Sürüm Güncelleme İhtiyacı:** Yok; mevcut `sqlcipher-android` ve `androidx.graphics.path` sürümleri Android 15+/16 16 KB sayfa boyutu gereksinimini doğrudan karşılamaktadır.

## 2. Kütüphane Tablosu
| APK İçi Yol | ELF Sınıfı | En Küçük `PT_LOAD p_align` | 16 KB Hizalı mı? |
|---|---|---:|---|
| `lib/arm64-v8a/libandroidx.graphics.path.so` | ELF64 | `16384` | **EVET** |
| `lib/arm64-v8a/libsqlcipher.so` | ELF64 | `16384` | **EVET** |
| `lib/armeabi-v7a/libandroidx.graphics.path.so` | ELF32 | `16384` | **EVET** |
| `lib/armeabi-v7a/libsqlcipher.so` | ELF32 | `16384` | **EVET** |
| `lib/x86/libandroidx.graphics.path.so` | ELF32 | `16384` | **EVET** |
| `lib/x86/libsqlcipher.so` | ELF32 | `16384` | **EVET** |
| `lib/x86_64/libandroidx.graphics.path.so` | ELF64 | `16384` | **EVET** |
| `lib/x86_64/libsqlcipher.so` | ELF64 | `16384` | **EVET** |

## 3. Tekrar Çalıştırma
```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools/check_16kb.ps1
```
