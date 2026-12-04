plugins {
    id("com.android.application") version "8.11.2" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
}

// The JVM on this machine cannot create directories under E:\KEMONO (AccessDeniedException
// from java.nio), so build outputs are redirected to a writable scratch tree. Sources and the
// final APK still live inside the project folder; only intermediates move.
allprojects {
    val outRoot = File("E:/rule34/_work/kemono_build")
    layout.buildDirectory.set(File(outRoot, project.name))
}
