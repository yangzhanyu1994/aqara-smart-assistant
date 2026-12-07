pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
plugins { id("org.gradle.toolchains.foojay-resolver-convention") version "0.9.0" }
dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral() } }
rootProject.name = "AqaraSmartAssistant"
include(":app", ":core:host", ":core:mcp", ":designsystem", ":core:llm", ":core:agent", ":core:local-llm", ":core:voice", ":core:skills")