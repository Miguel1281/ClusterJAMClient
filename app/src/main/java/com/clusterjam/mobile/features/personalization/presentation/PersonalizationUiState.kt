package com.clusterjam.mobile.features.personalization.presentation

import com.clusterjam.mobile.features.personalization.domain.*

enum class EditorStep {
    CHOOSE_TEMPLATE,
    EDIT,
    REVIEW,
}

enum class PersonalizationNotice {
    SAVED,
    COPIED,
    OCCUPIED_ZONE,
    PREVIEW_PENDING,
    UNCERTAIN,
    ROTATION_BLOCKED,
}

data class PersonalizationUiState(
    val editor: Boolean = false,
    val step: EditorStep = EditorStep.EDIT,
    val openedFromLibrary: Boolean = false,
    val loading: Boolean = false,
    val busy: Boolean = false,
    val uploading: Boolean = false,
    val designs: List<SavedDesign> = emptyList(),
    val designsCursor: String? = null,
    val templateOptions: List<DesignTemplate> = emptyList(),
    val templates: List<TemplateHeader> = emptyList(),
    val templatesCursor: String? = null,
    val template: DesignTemplate? = null,
    val pendingTemplateSwitchId: String? = null,
    val prints: List<PrintArtwork> = emptyList(),
    val printsCursor: String? = null,
    val saved: SavedDesign? = null,
    val selections: List<DesignSelection> = emptyList(),
    val imageGeometries: Map<String, ImageGeometry> = emptyMap(),
    val selectedZoneId: String? = null,
    val side: DesignSide = DesignSide.FRONT,
    val dirty: Boolean = false,
    val conflict: Boolean = false,
    val uncertain: Boolean = false,
    val previews: DesignPreviews? = null,
    val previewChecking: Boolean = false,
    val analysis: DesignAnalysis? = null,
    val error: PersonalizationFailureReason? = null,
    val notice: PersonalizationNotice? = null,
) {
    val selectedZone: PrintZone?
        get() = template?.zones?.find { it.id == selectedZoneId }

    val selectedApplication: DesignSelection?
        get() = selections.find { it.zoneId == selectedZoneId }

    val selectedGeometry: ImageGeometry?
        get() {
            val app = selectedApplication ?: return null
            val key = app.fileId ?: app.printVersionId ?: return null
            return imageGeometries[key] ?: app.transform?.let { transformAspectGeometry(it) }
        }

    val selectedTransform: ImageTransform?
        get() {
            val app = selectedApplication ?: return null
            val zone = selectedZone ?: return app.transform
            return app.transform
                ?: analysis?.applications?.find { it.zoneId == zone.id }?.placement
                ?: ImageTransformGeometry.initialTransform(
                    zone = zone,
                    size = zone.defaultSize,
                    geometry = selectedGeometry,
                    scalePreset = TransformSizePreset.LARGE,
                )
        }

    val frozen: Boolean
        get() = saved?.status == DesignStatus.CONGELADO

    val editable: Boolean
        get() = !busy && !loading && !frozen && !conflict && !uncertain && template?.active == true

    val canSave: Boolean
        get() = editable && (selections.isNotEmpty() || saved != null) && (dirty || saved == null)

    val canReview: Boolean
        get() = !loading && template != null && (selections.isNotEmpty() || saved != null)

    val zoneSurchargeSumCents: Long?
        get() {
            val currentTemplate = template ?: return null
            if (selections.isEmpty()) return 0L
            var total = 0L
            for (selection in selections) {
                val zone = currentTemplate.zones.find { it.id == selection.zoneId } ?: return null
                val size =
                    zone.sizes.find { it.id == selection.zoneSizeId }
                        ?: zone.defaultSize
                        ?: return null
                val cents = size.surchargeCents ?: return null
                total += cents
            }
            return total
        }

    val readyForCart: Boolean
        get() =
            saved != null &&
                !busy &&
                !loading &&
                !dirty &&
                !conflict &&
                !uncertain &&
                (frozen || previews?.ready == true)
}
