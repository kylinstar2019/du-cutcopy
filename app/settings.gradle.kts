// 仓库顺序：国内镜像直连优先，官方仓仅作兜底
pluginManagement {
  repositories {
    maven("https://maven.aliyun.com/repository/gradle-plugin")
    maven("https://maven.aliyun.com/repository/google")
    maven("https://maven.aliyun.com/repository/central")
    google()
    mavenCentral()
    gradlePluginPortal()
  }
}

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    maven("https://maven.aliyun.com/repository/google")
    maven("https://maven.aliyun.com/repository/central")
    // Kuikly 制品只发布在腾讯仓
    maven("https://mirrors.tencent.com/nexus/repository/maven-tencent/")
    google()
    mavenCentral()
  }
}

rootProject.name = "teleprompter"
include(":shared")
include(":androidApp")
