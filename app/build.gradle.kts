plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.autoledger"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.autoledger"
        minSdk = 26
        targetSdk = 34
        // 版本必须能区分新旧安装包：同一个 versionCode 的两次构建，系统与用户都分不出装的是哪一个。
        // 0.6.6(13)：支付宝付款完成页**没有交易时间**时，只要它是刚刚这次付款流程的完成页
        // （两分钟内、金额一致、唯一对应），就生成一条待确认补记，不再彻底漏记；
        // 历史页面依旧不会被记成今天的支出。配套修掉来源写死「微信」的页面转储标题。
        // 0.6.7(14)：商户证据传递、真实节点结构与显式字段取值、按交易时间关联。
        // 0.6.8(15)：商户缺失留空，不显示催补占位文案；解析规则不变。
        // 0.6.9(16)：无标签商户模板、确认页实付定位、订单元数据只补既有支出。
        versionCode = 16
        versionName = "0.6.9"
        // versionCode 之外还留一个构建时间：同一 versionCode 若再次打包，导出头仍能分辨。
        buildConfigField("long", "BUILD_TIME_MILLIS", System.currentTimeMillis().toString())
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        // 调试日志导出要带上真实版本号，避免文案里硬编码的版本和实际 APK 对不上。
        buildConfig = true
    }

    sourceSets {
        getByName("androidTest").assets.srcDir("$projectDir/schemas")
        // Optional local fixtures are packaged only into the test APK, never the application.
        getByName("androidTest").assets.srcDir(layout.buildDirectory.dir("generated/bill-fixtures"))
    }
    testOptions.unitTests.all { it.systemProperty("billSamples", providers.gradleProperty("billSampleDir").getOrElse("")) }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

// 导出 Room schema：迁移测试要靠它生成历史版本的数据库并校验升级结果。
// 之前 exportSchema = false，每次迁移只能用「装旧版 APK 再覆盖安装」人工验证。
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation("com.google.code.gson:gson:2.10.1")
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.core)
    implementation(libs.androidx.material.icons.extended)
    debugImplementation(libs.androidx.ui.tooling)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    testImplementation(libs.junit)

    androidTestImplementation(libs.androidx.room.testing)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
