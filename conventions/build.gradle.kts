plugins {
    `kotlin-dsl`
}

dependencies {
    // Maven Central (the Central Portal) publishing for a KMP library: POM, sources/javadoc jars,
    // signing. The same version the core used before it moved here.
    implementation("com.vanniktech:gradle-maven-publish-plugin:0.37.0")
    // The Kotlin compile tasks' type, for the metadata rule below: the builds bring the plugin itself.
    compileOnly("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.20")
}
