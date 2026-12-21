plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.edgarguitarist.reproductor"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.edgarguitarist.reproductor"
        minSdk = 28
        targetSdk = 35
        versionCode = 10
        versionName = "0.6.1"
    }

    // Misma llave de release que Lince y Clima si está configurada; si no, la debug.
    fun clave(nombre: String): String? =
        project.findProperty("LINCE_$nombre") as String? ?: System.getenv("LINCE_$nombre")
    val almacen = clave("STORE_FILE")?.takeIf { file(it).exists() }
    signingConfigs {
        if (almacen != null) {
            create("release") {
                storeFile = file(almacen)
                storePassword = clave("STORE_PASSWORD")
                keyAlias = clave("KEY_ALIAS")
                keyPassword = clave("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    // bcprov (lo trae smbj) repite manifiestos OSGi por versión de Java.
    packaging { resources { excludes += setOf("META-INF/versions/**", "META-INF/DEPENDENCIES") } }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended") // R8 deja solo los íconos usados
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    // 1.5.x es la última que compila con compileSdk 35 (el único SDK instalado).
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    implementation("androidx.media3:media3-cast:1.5.1") // CastPlayer: enviar a Chromecast / Google TV
    implementation("androidx.mediarouter:mediarouter:1.7.0") // MediaRouteButton
    implementation("androidx.appcompat:appcompat:1.7.0") // el diálogo de Cast exige un tema AppCompat
    implementation("androidx.work:work-runtime-ktx:2.10.0") // copias en segundo plano
    implementation("com.hierynomus:smbj:0.13.0") // SMB2/3: carpetas compartidas de Windows y NAS
    implementation("com.rapid7.client:dcerpc:0.12.13") // lista las carpetas compartidas de un equipo (NetShareEnum)

    testImplementation("junit:junit:4.13.2")
}
