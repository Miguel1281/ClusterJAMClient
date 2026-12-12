package com.clusterjam.mobile.features.personalization.presentation

import com.clusterjam.mobile.features.personalization.domain.*

enum class PersonalizationNotice {
    SAVED,
    COPIED,
    OCCUPIED_ZONE,
    PREVIEW_PENDING,
    UNCERTAIN,
}

data class PersonalizationUiState(
    val editor: Boolean = false,
    val openedFromLibrary: Boolean = false,
    val loading: Boolean = false,
    val busy: Boolean = false,
    val uploading: Boolean = false,
    val designs: List<SavedDesign> = emptyList(),
    val designsCursor: String? = null,
    val templates: List<TemplateHeader> = emptyList(),
    val templatesCursor: String? = null,
    val template: DesignTemplate? = null,
    val prints: List<PrintArtwork> = emptyList(),
    val printsCursor: String? = null,
    val saved: SavedDesign? = null,
    val selections: List<DesignSelection> = emptyList(),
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

    val frozen: Boolean
        get() = saved?.status == DesignStatus.CONGELADO

    val editable: Boolean
        get() = !busy && !loading && !frozen && !conflict && !uncertain && template?.active == true

    val canSave: Boolean
        get() = editable && (selections.isNotEmpty() || saved != null) && (dirty || saved == null)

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
