plugins {
    id("java")
    kotlin("jvm") version "2.5.0"
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "com.github.gomanel"
version = "0.2.2"

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    intellijPlatform {
        // IntelliJ IDEA unificado como alvo de compilação: desde a 2025.3 a
        // JetBrains parou de publicar o IC separadamente (ideaIC não existe
        // para 2026.3). O plugin usa apenas APIs de plataforma, portanto
        // funciona no Rider e em qualquer IDE baseada em IntelliJ.
        intellijIdea("2026.3")
        pluginVerifier()
    }

    // Acesso ao SQLite (sessions.db) — mesma engine que o Cline usa.
    implementation("org.xerial:sqlite-jdbc:3.50.1.0")

    // Testes unitários (kotlin-test sobre JUnit 5; engine/launcher transitivos).
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit5:2.5.0")
}

intellijPlatform {
    pluginConfiguration {
        id = "com.github.gomanel.cline.rider.backup"
        name = "Cline Backup"
        // A descrição detalhada (CDATA) vive em plugin.xml; não definir aqui
        // para evitar sobrescrita + warning do IPGP.
        vendor {
            name = "gomanel"
        }
        ideaVersion {
            // 263 = plataforma 2026.3. Sem limite superior (untilBuild não definido).
            sinceBuild = "263"
        }
    }
}

tasks {
    test {
        useJUnitPlatform()
    }

    // Evita inicialização de IDE headless durante o build (falharia em CI/servidor).
    buildSearchableOptions {
        enabled = false
    }
}