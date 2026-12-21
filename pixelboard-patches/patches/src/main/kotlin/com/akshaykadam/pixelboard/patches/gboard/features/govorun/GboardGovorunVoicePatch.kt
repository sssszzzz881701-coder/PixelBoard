package com.akshaykadam.pixelboard.patches.gboard.features.govorun

import com.akshaykadam.pixelboard.patches.gboard.shared.childElements
import com.akshaykadam.pixelboard.patches.gboard.shared.ensureManifestUsesPermission
import com.akshaykadam.pixelboard.patches.gboard.shared.gboardPatchesExtensionCarrierPatch
import com.akshaykadam.pixelboard.patches.gboard.shared.isMethodReference
import com.akshaykadam.pixelboard.patches.gboard.shared.manifestAndroidAttribute
import com.akshaykadam.pixelboard.patches.gboard.shared.runtimeabi.RuntimeAbiCatalog
import com.akshaykadam.pixelboard.patches.gboard.shared.runtimeabi.RuntimeCallEmitter
import com.akshaykadam.pixelboard.patches.gboard.shared.runtimeabi.RuntimeCallId
import com.akshaykadam.pixelboard.patches.gboard.shared.setManifestAndroidAttribute
import com.akshaykadam.pixelboard.patches.shared.Constants.COMPATIBILITY_GBOARD
import com.akshaykadam.pixelboard.patches.shared.addInstructions
import com.akshaykadam.pixelboard.patches.shared.bytecodePatch
import com.akshaykadam.pixelboard.patches.shared.resourcePatch

private const val GOVORUN_PACKAGE = "com.govorun.lite"

internal val gboardGovorunVoicePatch = bytecodePatch(
    description = "Hook InputMethodService lifecycle for optional Govorun Recognition API dictation.",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    dependsOn(gboardPatchesExtensionCarrierPatch)

    execute {
        val startCall = RuntimeCallId.GOVORUN_RUNTIME_ON_START_INPUT_VIEW
        val startRef = RuntimeAbiCatalog.abi(startCall).reference
        val startClass = classDefByOrNull { classDef ->
            classDef.methods.any { m ->
                m.name == "onStartInputView" &&
                    m.parameterTypes == listOf("Landroid/view/inputmethod/EditorInfo;", "Z") &&
                    m.returnType == "V"
            }
        }
        if (startClass != null) {
            val mutableClass = mutableClassDefBy(startClass)
            val method = mutableClass.methods.firstOrNull { m ->
                m.name == "onStartInputView" &&
                    m.parameterTypes == listOf("Landroid/view/inputmethod/EditorInfo;", "Z") &&
                    m.returnType == "V"
            }
            val instructions = method?.implementation?.instructions
            if (method != null && instructions != null &&
                instructions.none { it.isMethodReference(startRef) }
            ) {
                method.addInstructions(0, "invoke-static/range {p0 .. p0}, $startRef")
            }
        }

        val finishCall = RuntimeCallId.GOVORUN_RUNTIME_ON_FINISH_INPUT_VIEW
        val finishRef = RuntimeAbiCatalog.abi(finishCall).reference
        val finishClass = classDefByOrNull { classDef ->
            classDef.methods.any { m ->
                m.name == "onFinishInputView" &&
                    m.parameterTypes == listOf("Z") &&
                    m.returnType == "V"
            }
        }
        if (finishClass != null) {
            val mutableClass = mutableClassDefBy(finishClass)
            val method = mutableClass.methods.firstOrNull { m ->
                m.name == "onFinishInputView" &&
                    m.parameterTypes == listOf("Z") &&
                    m.returnType == "V"
            }
            val instructions = method?.implementation?.instructions
            if (method != null && instructions != null &&
                instructions.none { it.isMethodReference(finishRef) }
            ) {
                method.addInstructions(0, "invoke-static/range {p0 .. p0}, $finishRef")
            }
        }
    }
}

internal val gboardGovorunManifestPatch = resourcePatch(
    description = "Declare Android package visibility (<queries>) for Govorun Recognition API.",
) {
    compatibleWith(COMPATIBILITY_GBOARD)

    execute {
        document("AndroidManifest.xml").use { doc ->
            val manifest = doc.documentElement
            ensureManifestUsesPermission(doc, manifest, "android.permission.RECORD_AUDIO")

            val queries = manifest.childElements("queries").firstOrNull()
                ?: doc.createElement("queries").also { created ->
                    val app = manifest.childElements("application").firstOrNull()
                    if (app == null) {
                        manifest.appendChild(created)
                    } else {
                        manifest.insertBefore(created, app)
                    }
                }

            val hasGovorun = queries.childElements("package").any {
                it.manifestAndroidAttribute("name") == GOVORUN_PACKAGE
            }
            if (!hasGovorun) {
                val pkgEl = doc.createElement("package")
                pkgEl.setManifestAndroidAttribute("name", GOVORUN_PACKAGE)
                queries.appendChild(pkgEl)
            }
        }
    }
}
