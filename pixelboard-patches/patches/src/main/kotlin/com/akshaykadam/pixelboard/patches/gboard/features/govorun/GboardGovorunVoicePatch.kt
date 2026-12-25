package com.akshaykadam.pixelboard.patches.gboard.features.govorun

import com.android.tools.smali.dexlib2.iface.ClassDef
import com.akshaykadam.pixelboard.patches.gboard.shared.childElements
import com.akshaykadam.pixelboard.patches.gboard.shared.ensureManifestUsesPermission
import com.akshaykadam.pixelboard.patches.gboard.shared.gboardPatchesExtensionCarrierPatch
import com.akshaykadam.pixelboard.patches.gboard.shared.isMethodReference
import com.akshaykadam.pixelboard.patches.gboard.shared.manifestAndroidAttribute
import com.akshaykadam.pixelboard.patches.gboard.shared.runtimeabi.RuntimeAbiCatalog
import com.akshaykadam.pixelboard.patches.gboard.shared.runtimeabi.RuntimeCallId
import com.akshaykadam.pixelboard.patches.gboard.shared.setManifestAndroidAttribute
import com.akshaykadam.pixelboard.patches.shared.Constants.COMPATIBILITY_GBOARD
import com.akshaykadam.pixelboard.patches.shared.addInstructions
import com.akshaykadam.pixelboard.patches.shared.bytecodePatch
import com.akshaykadam.pixelboard.patches.shared.resourcePatch

private const val GOVORUN_PACKAGE = "com.govorun.lite"

internal val gboardGovorunVoicePatch = bytecodePatch(
    description = "Hook InputMethodService lifecycle for optional Govorun Recognition API dictation and trackpad.",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    dependsOn(gboardPatchesExtensionCarrierPatch)

    execute {
        val imsBaseTypes = setOf("Landroid/inputmethodservice/InputMethodService;")
        val allClassesByType = mutableMapOf<String, ClassDef>()
        classDefByOrNull { c ->
            allClassesByType[c.type] = c
            false
        }

        fun extendsInputMethodService(classDef: ClassDef): Boolean {
            var superType = classDef.superclass
            val visited = mutableSetOf<String>()
            while (superType != null && visited.add(superType)) {
                if (superType in imsBaseTypes) return true
                superType = allClassesByType[superType]?.superclass
            }
            return false
        }

        val imeClasses = allClassesByType.values.filter { classDef ->
            extendsInputMethodService(classDef) &&
                classDef.methods.any { m ->
                    m.name == "onStartInputView" &&
                        m.parameterTypes == listOf("Landroid/view/inputmethod/EditorInfo;", "Z") &&
                        m.returnType == "V" &&
                        m.implementation != null
                }
        }.ifEmpty {
            listOfNotNull(
                classDefByOrNull { classDef ->
                    classDef.methods.any { m ->
                        m.name == "onStartInputView" &&
                            m.parameterTypes == listOf("Landroid/view/inputmethod/EditorInfo;", "Z") &&
                            m.returnType == "V" &&
                            m.implementation != null
                    }
                }
            )
        }
        if (imeClasses.isEmpty()) {
            error("GboardGovorunVoicePatch: could not find any InputMethodService class with onStartInputView")
        }

        val startRef = RuntimeAbiCatalog.abi(RuntimeCallId.GOVORUN_RUNTIME_ON_START_INPUT_VIEW).reference
        val finishRef = RuntimeAbiCatalog.abi(RuntimeCallId.GOVORUN_RUNTIME_ON_FINISH_INPUT_VIEW).reference
        val trackpadAttachRef = "Lcom/akshaykadam/pixelboard/extension/govorun/GboardTrackpadRuntime;->attachToService(Landroid/inputmethodservice/InputMethodService;)V"
        val updateSelectionRef = "Lcom/akshaykadam/pixelboard/extension/govorun/GboardTrackpadRuntime;->onUpdateSelection(Landroid/inputmethodservice/InputMethodService;)V"

        for (imeClass in imeClasses) {
            val mutableClass = mutableClassDefBy(imeClass)
            val startMethod = mutableClass.methods.firstOrNull { m ->
                m.name == "onStartInputView" &&
                    m.parameterTypes == listOf("Landroid/view/inputmethod/EditorInfo;", "Z") &&
                    m.returnType == "V" &&
                    m.implementation != null
            }
            if (startMethod != null) {
                if (startMethod.implementation?.instructions?.none { it.isMethodReference(trackpadAttachRef) } == true) {
                    startMethod.addInstructions(0, "invoke-static/range {p0 .. p0}, $trackpadAttachRef")
                }
                if (startMethod.implementation?.instructions?.none { it.isMethodReference(startRef) } == true) {
                    startMethod.addInstructions(0, "invoke-static/range {p0 .. p0}, $startRef")
                }
            }
            val finishMethod = mutableClass.methods.firstOrNull { m ->
                m.name == "onFinishInputView" &&
                    m.parameterTypes == listOf("Z") &&
                    m.returnType == "V" &&
                    m.implementation != null
            }
            if (finishMethod != null) {
                if (finishMethod.implementation?.instructions?.none { it.isMethodReference(finishRef) } == true) {
                    finishMethod.addInstructions(
                    0,
                    """
                    invoke-static/range {p0 .. p0}, $finishRef
                    invoke-static/range {p0 .. p0}, Lcom/akshaykadam/pixelboard/extension/govorun/ReikoVoiceRouter;->onKeyboardHidden(Landroid/content/Context;)V
                    """.trimIndent(),
                )
                }
            }
            val updateSelMethod = mutableClass.methods.firstOrNull { m ->
                m.name == "onUpdateSelection" &&
                    m.parameterTypes == listOf("I", "I", "I", "I", "I", "I") &&
                    m.returnType == "V" &&
                    m.implementation != null
            }
            if (updateSelMethod != null) {
                if (updateSelMethod.implementation?.instructions?.none { it.isMethodReference(updateSelectionRef) } == true) {
                    updateSelMethod.addInstructions(0, "invoke-static/range {p0 .. p0}, $updateSelectionRef")
                }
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
            ensureManifestUsesPermission(doc, manifest, "android.permission.POST_NOTIFICATIONS")
            ensureManifestUsesPermission(doc, manifest, "android.permission.POST_PROMOTED_NOTIFICATIONS")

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
            val hasRecognitionIntent = queries.childElements("intent").any { intentEl ->
                intentEl.childElements("action").any {
                    it.manifestAndroidAttribute("name") == "com.govorun.api.RECOGNITION_SERVICE"
                }
            }
            if (!hasRecognitionIntent) {
                val intentEl = doc.createElement("intent")
                val actionEl = doc.createElement("action")
                actionEl.setManifestAndroidAttribute("name", "com.govorun.api.RECOGNITION_SERVICE")
                intentEl.appendChild(actionEl)
                queries.appendChild(intentEl)
            }
        }
    }
}
