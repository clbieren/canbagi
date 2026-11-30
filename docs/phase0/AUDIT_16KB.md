# CanBağı — 16 KB Sayfa Hizalama Denetimi (`AUDIT_16KB.md`)

**Tarih:** 2026-11-30 · **Faz:** 9.5 (G8) + **9.6 (G2)** · **Betik:** `tools/check_16kb.ps1` · **Araç:** Android SDK `build-tools/37.0.0/zipalign.exe`

## 1. APK Varyantları Özeti (Debug & Release)
| Varyant | APK Yolu | `zipalign -P 16 -c 4` | ELF `PT_LOAD p_align >= 16384` | Sonuç |
|---|---|---|---|---|
| **Debug (`standardDebug`)** | `android/app/build/outputs/apk/standard/debug/app-standard-debug.apk` | **GEÇTİ (`exit=0`)** | **8/8 `.so` (`16384`)** | **16 KB UYUMLU** |
| **Release (`standardRelease`, R8, imzasız)** | `android/app/build/outputs/apk/standard/release/app-standard-release-unsigned.apk` | **GEÇTİ (`exit=0`)** | **8/8 `.so` (`16384`)** | **16 KB UYUMLU** |

- **Sürüm Güncelleme İhtiyacı:** Yok; `libsqlcipher.so` ve `libandroidx.graphics.path.so` hem Debug hem R8 Release APK'larında 16 KB (16384 B) hizalıdır.

## 2. Kütüphane Tablosu (Debug & Release Ortak Sonuç)
| Varyant | APK İçi Yol | ELF Sınıfı | En Küçük `PT_LOAD p_align` | 16 KB Hizalı mı? |
|---|---|---|---:|---|
| Debug / Release | `lib/arm64-v8a/libandroidx.graphics.path.so` | ELF64 | `16384` | **EVET** |
| Debug / Release | `lib/arm64-v8a/libsqlcipher.so` | ELF64 | `16384` | **EVET** |
| Debug / Release | `lib/armeabi-v7a/libandroidx.graphics.path.so` | ELF32 | `16384` | **EVET** |
| Debug / Release | `lib/armeabi-v7a/libsqlcipher.so` | ELF32 | `16384` | **EVET** |
| Debug / Release | `lib/x86/libandroidx.graphics.path.so` | ELF32 | `16384` | **EVET** |
| Debug / Release | `lib/x86/libsqlcipher.so` | ELF32 | `16384` | **EVET** |
| Debug / Release | `lib/x86_64/libandroidx.graphics.path.so` | ELF64 | `16384` | **EVET** |
| Debug / Release | `lib/x86_64/libsqlcipher.so` | ELF64 | `16384` | **EVET** |

## 3. Tekrar Çalıştırma
```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools/check_16kb.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tools/check_16kb.ps1 -ApkPath android/app/build/outputs/apk/standard/release/app-standard-release-unsigned.apk
```
