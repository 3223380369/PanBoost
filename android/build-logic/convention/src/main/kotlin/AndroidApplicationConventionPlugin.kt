import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension

/**
 * application 模块通用约定（第 1 周）。
 *
 * compileSdk 36 / targetSdk 36（第 5 周收官：Android 16；公共
 * Download 写入走 MediaStore 零权限正统路径——无需也不申请
 * MANAGE_EXTERNAL_STORAGE）；minSdk 26 覆盖 97%+ 设备且
 * WorkManager / MediaStore 无兼容负担。Java/Kotlin 统一 17。
 */
class AndroidApplicationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("com.android.application")
            pluginManager.apply("org.jetbrains.kotlin.android")

            extensions.configure<com.android.build.api.dsl.ApplicationExtension> {
                compileSdk = 37
                compileSdkMinor = 1
                defaultConfig {
                    minSdk = 26
                    targetSdk = 36
                    // 版本从新仓库起算（简洁语义）
                    versionCode = 38
                    versionName = "0.36.0"
                    testInstrumentationRunner =
                        "androidx.test.runner.AndroidJUnitRunner"
                }
                compileOptions {
                    sourceCompatibility = JavaVersion.VERSION_17
                    targetCompatibility = JavaVersion.VERSION_17
                }
                buildTypes {
                    release {
                        // v0.22：恢复 R8 全模式 + 资源收缩。
                        // 旧版交付"完整包"导致 12MB 里 11.7MB 全是未裁剪 dex
                        // （95.5%）：material-icons-extended 的 3000+ 图标、
                        // Compose 未用路径全被打进包里。App 自身代码由
                        // proguard-rules 全 keep，裁剪只作用在依赖库上。
                        isMinifyEnabled = true
                        isShrinkResources = true
                        proguardFiles(
                            getDefaultProguardFile("proguard-android-optimize.txt"),
                            "proguard-rules.pro"
                        )
                    }
                }
                packaging {
                    resources {
                        // 去掉依赖库带进来的许可证/元数据冗余（运行时无用）
                        excludes += setOf(
                            "META-INF/LICENSE*",
                            "META-INF/NOTICE*",
                            "META-INF/*.kotlin_module",
                            "META-INF/DEPENDENCIES",
                            "META-INF/AL2.0",
                            "META-INF/LGPL2.1",
                        )
                    }
                }
            }
            extensions.configure<KotlinAndroidProjectExtension> {
                compilerOptions {
                    jvmTarget.set(JvmTarget.JVM_17)
                    // v0.22：全局开启 M3 Expressive / M3 实验 API（组件库统一使用）
                    freeCompilerArgs.addAll(
                        "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
                        "-opt-in=androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
                    )
                }
            }
        }
    }
}
