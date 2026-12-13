plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.ksp) apply false
}

// Faz 14.2 G2(a): Üretim ve release kodunda mutasyon kalıntısını ASLA bırakma.
val verifyNoMutationResidue by tasks.registering {
    group = "verification"
    description = "Fails build if src/main or src/release contains mutation residue markers."
    doLast {
        val roots = mutableListOf(
            file("app/src/main"),
            file("app/src/release"),
            file("core/src/main"),
            file("protocol/src/main"),
            file("../server/src/main")
        )
        val extraDirProp = findProperty("mutationScanExtraDir")?.toString()?.trim()
        if (!extraDirProp.isNullOrEmpty()) {
            roots.add(file(extraDirProp))
        }
        val patterns = listOf(
            "MUTATION" to Regex("""\bMUTATION\b"""),
            "F1*_M*" to Regex("""\bF1[0-9]*_M\d*\b"""),
            "verifier = { true }" to Regex("""verifier\s*=\s*\{\s*true\s*\}"""),
            "return true // mutation" to Regex("""return\s+true\s*//\s*mutation""", RegexOption.IGNORE_CASE)
        )
        val violations = mutableListOf<String>()
        for (root in roots) {
            if (!root.exists()) continue
            root.walkTopDown()
                .filter { it.isFile && (it.extension == "kt" || it.extension == "java") }
                .forEach { file ->
                    file.readLines(Charsets.UTF_8).forEachIndexed { idx, line ->
                        for ((label, regex) in patterns) {
                            if (regex.containsMatchIn(line)) {
                                violations.add("${file.absolutePath}:${idx + 1} matches [$label]: ${line.trim()}")
                            }
                        }
                    }
                }
        }
        if (violations.isNotEmpty()) {
            throw GradleException("Mutation residue guard failed:\n" + violations.joinToString("\n"))
        }
    }
}

subprojects {
    tasks.matching {
        it.name.startsWith("assemble") ||
            it.name == "test" ||
            it.name == "testStandardDebugUnitTest" ||
            it.name == "check"
    }.configureEach {
        dependsOn(rootProject.tasks.named("verifyNoMutationResidue"))
    }
}
