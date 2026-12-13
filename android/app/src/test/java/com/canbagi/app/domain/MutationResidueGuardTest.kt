package com.canbagi.app.domain

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Faz 14.2 G2 — Mutasyon kalıntısı koruma kapıları kırmızı->yeşil testleri:
 * - Gradle `verifyNoMutationResidue` görevi + `assemble`/`test`/`check` bağlantıları
 * - `tools/hooks/pre-commit`, `tools/install_hooks.ps1`, `.git/hooks/pre-commit`
 * - `tools/run_mutation.ps1` temiz başlangıç + `try/finally` + `git diff --exit-code`
 */
class MutationResidueGuardTest {

    private fun repoRoot(): File {
        var cur: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (cur != null) {
            if (File(cur, "android/build.gradle.kts").exists() && File(cur, "tools").isDirectory) {
                return cur
            }
            cur = cur.parentFile
        }
        error("Repo root bulunamadi (user.dir=${System.getProperty("user.dir")})")
    }

    @Test
    fun g2_gradleBuildDefinesAndWiresVerifyNoMutationResidue() {
        val gradleFile = File(repoRoot(), "android/build.gradle.kts")
        assertTrue("android/build.gradle.kts mevcut olmalidir", gradleFile.exists())
        val content = gradleFile.readText(Charsets.UTF_8)

        assertTrue(
            "android/build.gradle.kts verifyNoMutationResidue gorevini tanimlamalidir",
            content.contains("verifyNoMutationResidue")
        )
        assertTrue(
            "verifyNoMutationResidue MUTATION kalibini kontrol etmelidir",
            content.contains("MUTATION")
        )
        assertTrue(
            "verifyNoMutationResidue F1[0-9]*_M kalibini kontrol etmelidir",
            content.contains("F1[0-9]*_M")
        )
        assertTrue(
            "verifyNoMutationResidue verifier = { true } kalibini kontrol etmelidir",
            content.contains("verifier")
        )
        assertTrue(
            "verifyNoMutationResidue return true // mutation kalibini kontrol etmelidir",
            content.contains("mutation")
        )
        assertTrue(
            "verifyNoMutationResidue src/main ve src/release koklerini taramalidir",
            content.contains("src/main") && content.contains("src/release")
        )
        assertTrue(
            "assemble, test ve check gorevleri verifyNoMutationResidue gorevine baglanmalidir",
            content.contains("dependsOn(rootProject.tasks.named(\"verifyNoMutationResidue\"))")
        )
    }

    @Test
    fun g2_preCommitHookAndInstallerRejectMutationResidue() {
        val root = repoRoot()
        val hookTemplate = File(root, "tools/hooks/pre-commit")
        val installer = File(root, "tools/install_hooks.ps1")
        val installedHook = File(root, ".git/hooks/pre-commit")

        assertTrue("tools/hooks/pre-commit mevcut olmalidir", hookTemplate.exists())
        assertTrue("tools/install_hooks.ps1 mevcut olmalidir", installer.exists())
        assertTrue(".git/hooks/pre-commit yuklenmis olmalidir", installedHook.exists())

        val hookText = hookTemplate.readText(Charsets.UTF_8)
        assertTrue("pre-commit staged src/main ve src/release dosyalarini kontrol etmelidir", hookText.contains("src/main") && hookText.contains("src/release"))
        assertTrue("pre-commit MUTATION kalibini reddetmelidir", hookText.contains("MUTATION") && hookText.contains("F1[0-9]*_M"))

        val installedText = installedHook.readText(Charsets.UTF_8)
        assertTrue(".git/hooks/pre-commit verify kurali icermelidir", installedText.contains("MUTATION"))
    }

    @Test
    fun g2_mutationRunnerScriptEnforcesCleanStartTryFinallyRevert() {
        val script = File(repoRoot(), "tools/run_mutation.ps1")
        assertTrue("tools/run_mutation.ps1 mevcut olmalidir", script.exists())
        val content = script.readText(Charsets.UTF_8)

        assertTrue("run_mutation.ps1 git status --porcelain temizlik kontrolu yapmalidir", content.contains("status --porcelain"))
        assertTrue("run_mutation.ps1 try/finally icermelidir", content.contains("try") && content.contains("finally"))
        assertTrue("run_mutation.ps1 finally icinde git checkout -- ile geri almalidir", content.contains("checkout --"))
        assertTrue("run_mutation.ps1 sonunda git diff --exit-code kontrolu yapmalidir", content.contains("diff --exit-code"))
    }
}
