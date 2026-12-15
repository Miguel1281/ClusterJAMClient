import com.android.build.api.variant.BuildConfigField
import java.net.URI
import java.time.Duration
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import org.gradle.testing.jacoco.plugins.JacocoTaskExtension

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

abstract class GenerateDebugNetworkSecurityConfig : DefaultTask() {
    @get:Input abstract val gatewayHost: Property<String>
    @get:Input abstract val allowHttp: Property<Boolean>
    @get:OutputDirectory abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun generate() {
        val host = gatewayHost.get()
        require(Regex("[A-Za-z0-9.:-]+").matches(host))
        val xml = outputDirectory.file("xml/network_security_config.xml").get().asFile
        xml.parentFile.mkdirs()
        val loopbacks =
            listOf("localhost", "127.0.0.1", "::1")
                .filterNot { it.equals(host, ignoreCase = true) }
                .joinToString("\n") { "        <domain includeSubdomains=\"false\">$it</domain>" }
        xml.writeText(
            """<?xml version="1.0" encoding="utf-8"?>
<network-security-config>
    <base-config cleartextTrafficPermitted="false">
        <trust-anchors><certificates src="system" /></trust-anchors>
    </base-config>
    <!-- Debug HTTP is limited to the configured gateway and device loopback for local tests. -->
    <domain-config cleartextTrafficPermitted="${allowHttp.get()}">
        <domain includeSubdomains="false">$host</domain>
        <trust-anchors>
            <certificates src="system" />
        </trust-anchors>
    </domain-config>
    <domain-config cleartextTrafficPermitted="true">
$loopbacks
    </domain-config>
</network-security-config>
""",
        )
    }
}

val robolectricSdk = configurations.create("robolectricSdk")
val prepareRobolectricSdk =
    tasks.register<Copy>("prepareRobolectricSdk") {
        from(robolectricSdk)
        into(layout.buildDirectory.dir("robolectric-sdk"))
    }

val distributeApk =
    providers.gradleProperty("distributeApk").map(String::toBooleanStrict).orElse(false).get()
val stripePublishableKey = providers.gradleProperty("stripePublishableKey").orElse("").get().trim()

require(
    stripePublishableKey.isEmpty() ||
        Regex("^pk_(test|live)_[A-Za-z0-9_]+$").matches(stripePublishableKey),
) {
    "stripePublishableKey must be a Stripe publishable key (pk_test_ or pk_live_). Never use a secret key."
}

val configuredApiBaseUrl = providers.gradleProperty("apiBaseUrl")
val apkVersionCode =
    providers
        .gradleProperty("apkVersionCode")
        .map { value ->
            value.toIntOrNull()?.takeIf { it in 1..2_100_000_000 }
                ?: error("apkVersionCode must be an integer between 1 and 2100000000.")
        }
        .orElse(1)
        .get()

if (distributeApk) {
    require(configuredApiBaseUrl.isPresent) {
        "Distributed APKs require an explicit apiBaseUrl reachable from physical devices."
    }
    require(providers.gradleProperty("apkVersionCode").isPresent && apkVersionCode > 1) {
        "Distributed APKs require an explicit incremental apkVersionCode greater than 1."
    }
}

fun serviceBaseUrl(value: String, propertyName: String): String {
    val uri = URI(value.trim())
    require(uri.scheme in setOf("http", "https") && !uri.host.isNullOrBlank()) {
        "$propertyName must be an absolute HTTP or HTTPS URL."
    }
    require(uri.userInfo == null && uri.query == null && uri.fragment == null) {
        "$propertyName must not include credentials, a query or a fragment."
    }
    if (distributeApk) {
        val host = uri.host.lowercase()
        require(
            host !in
                setOf(
                    "10.0.2.2",
                    "10.0.3.2",
                    "localhost",
                    "0.0.0.0",
                    "[::1]",
                    "::1",
                    "192.168.1.x",
                ) && !host.startsWith("127.") && !host.endsWith(".localhost"),
        ) {
            "$propertyName must use a real LAN or published host, not an emulator or placeholder."
        }
    }
    return uri.toASCIIString().let { if (it.endsWith("/")) it else "$it/" }
}

val apiBaseUrl =
    serviceBaseUrl(
        configuredApiBaseUrl.orElse("http://10.0.2.2:8000/").get(),
        "apiBaseUrl",
    )

android {
    namespace = "com.clusterjam.mobile"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.clusterjam.mobile"
        minSdk = 24
        targetSdk = 37
        versionCode = apkVersionCode
        versionName = if (distributeApk) "1.0-test.$apkVersionCode" else "1.0"
        buildConfigField("String", "STRIPE_PUBLISHABLE_KEY", "\"$stripePublishableKey\"")
        buildConfigField("String", "API_BASE_URL", "\"$apiBaseUrl\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    if (distributeApk) {
        signingConfigs {
            create("testing") {
                fun signingValue(name: String): String =
                    providers.environmentVariable(name).orNull?.takeIf { it.isNotBlank() }
                        ?: error("Missing testing signing environment variable: $name")

                storeFile = file(signingValue("CLUSTERJAM_KEYSTORE_PATH"))
                require(storeFile?.isFile == true) { "Testing keystore file does not exist." }
                storePassword = signingValue("CLUSTERJAM_KEYSTORE_PASSWORD")
                keyAlias = signingValue("CLUSTERJAM_KEY_ALIAS")
                keyPassword = signingValue("CLUSTERJAM_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            enableUnitTestCoverage = true
            if (distributeApk) signingConfig = signingConfigs.getByName("testing")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }
    testCoverage { jacocoVersion = "0.8.14" }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.timeout.set(Duration.ofMinutes(10))
            it.testLogging {
                events("started", "passed", "failed", "skipped")
                exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
            }
            it.dependsOn(prepareRobolectricSdk)
            it.extensions.findByType(JacocoTaskExtension::class.java)?.apply {
                isIncludeNoLocationClasses = true
                excludes = listOf("jdk.internal.*")
            }
            it.systemProperty("robolectric.offline", "true")
            it.systemProperty(
                "robolectric.dependency.dir",
                layout.buildDirectory.dir("robolectric-sdk").get().asFile.absolutePath,
            )
            it.jvmArgs(
                "--enable-native-access=ALL-UNNAMED",
                "--add-opens=java.base/java.lang=ALL-UNNAMED",
                "--add-opens=java.base/java.util=ALL-UNNAMED",
                "--add-opens=java.base/java.io=ALL-UNNAMED",
                "--add-opens=java.base/java.net=ALL-UNNAMED",
                "--add-opens=java.base/java.security=ALL-UNNAMED",
                "--add-opens=java.base/java.text=ALL-UNNAMED",
                "--add-opens=java.base/jdk.internal.access=ALL-UNNAMED",
                "--add-opens=java.desktop/java.awt.font=ALL-UNNAMED",
                "--add-opens=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED",
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        buildConfig = true
        compose = true
    }
}

val debugNetworkConfig =
    tasks.register<GenerateDebugNetworkSecurityConfig>("generateDebugNetworkSecurityConfig") {
        val gateway = URI(apiBaseUrl)
        gatewayHost.set(gateway.host.removeSurrounding("[", "]"))
        allowHttp.set(gateway.scheme == "http")
        outputDirectory.set(layout.buildDirectory.dir("generated/debugNetworkConfig/res"))
    }

androidComponents {
    onVariants(selector().withBuildType("debug")) { variant ->
        variant.sources.res?.addGeneratedSourceDirectory(
            debugNetworkConfig,
            GenerateDebugNetworkSecurityConfig::outputDirectory,
        )
    }
    onVariants(selector().withBuildType("release")) { variant ->
        requireNotNull(variant.buildConfigFields)
            .put(
                "API_BASE_URL",
                configuredApiBaseUrl.orElse("").map { explicit ->
                    require(explicit.isNotBlank() && URI(explicit.trim()).scheme == "https") {
                        "Release requires an explicit HTTPS apiBaseUrl."
                    }
                    BuildConfigField(
                        "String",
                        "\"$apiBaseUrl\"",
                        "Explicit HTTPS gateway URL for release",
                    )
                },
            )
    }
}

dependencies {
    implementation(libs.stripe.paymentsheet)
    implementation(libs.androidx.lifecycle.process)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    add(robolectricSdk.name, libs.robolectric.sdk)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.okhttp.mockwebserver)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.gson)
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.androidx.security.crypto)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
}
