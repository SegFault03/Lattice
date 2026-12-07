// Resolves Maven Central through mirrors and drops repo.maven.apache.org, which answers shared CI hosts and cloud
// sessions with HTTP 429. Installed into GRADLE_USER_HOME/init.d by scripts/install-gradle-mirror.py; see
// docs/CLOUD_BUILDS.md. Gradle does not fall back to another repository on 429, so Central must not be asked.
val centralMirror = "https://maven-central.storage-download.googleapis.com/maven2"
val huaweiMirror = "https://repo.huaweicloud.com/repository/maven"
val jetbrainsDeps = "https://cache-redirector.jetbrains.com/intellij-dependencies"
val jetbrainsReleases = "https://cache-redirector.jetbrains.com/www.jetbrains.com/intellij-repository/releases"

fun org.gradle.api.artifacts.dsl.RepositoryHandler.prependMirror() {
    val deps = maven { name = "jetbrainsDepsMirror"; url = uri(jetbrainsDeps) }
    remove(deps)
    add(0, deps)
    val releases = maven { name = "jetbrainsReleasesMirror"; url = uri(jetbrainsReleases) }
    remove(releases)
    add(0, releases)
    val mirror = maven { name = "centralMirror"; url = uri(centralMirror) }
    remove(mirror)
    add(0, mirror)
    val huawei = maven { name = "huaweiMirror"; url = uri(huaweiMirror) }
    remove(huawei)
    add(1, huawei)
    // Dynamic versions query every repository for metadata, so one 429 from Central fails the build: drop Central.
    removeAll { it is org.gradle.api.artifacts.repositories.MavenArtifactRepository && it.url.host in setOf("repo.maven.apache.org", "repo1.maven.org") }
}

beforeSettings {
    pluginManagement.repositories.prependMirror()
    pluginManagement.repositories.gradlePluginPortal()
}

beforeProject {
    buildscript.repositories.prependMirror()
    repositories.prependMirror()
}

// The build script declares Central after beforeProject has run, so drop it again once the project is evaluated.
afterProject {
    buildscript.repositories.removeAll { it is org.gradle.api.artifacts.repositories.MavenArtifactRepository && it.url.host in setOf("repo.maven.apache.org", "repo1.maven.org") }
    repositories.removeAll { it is org.gradle.api.artifacts.repositories.MavenArtifactRepository && it.url.host in setOf("repo.maven.apache.org", "repo1.maven.org") }
}
