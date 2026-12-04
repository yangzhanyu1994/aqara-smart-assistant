pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral() } }
rootProject.name = "AqaraSmartAssistant"
include(":app", ":core:host", ":core:mcp", ":designsystem", ":core:llm", ":core:voice", ":core:skills")
