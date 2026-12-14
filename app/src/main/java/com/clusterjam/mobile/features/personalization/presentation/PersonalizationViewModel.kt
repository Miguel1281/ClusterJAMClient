package com.clusterjam.mobile.features.personalization.presentation

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clusterjam.mobile.features.auth.domain.model.SessionState
import com.clusterjam.mobile.features.auth.domain.repository.AuthRepository
import com.clusterjam.mobile.features.personalization.domain.*
import java.math.BigDecimal
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class PersonalizationViewModel(
    private val repository: PersonalizationRepository,
    private val auth: AuthRepository,
    private val imageReader: PersonalizationImageReader,
    private val savedState: SavedStateHandle = SavedStateHandle(),
    private val clearImageCache: () -> Unit = {},
    private val previewIntervalMillis: Long = 1500,
    private val previewAttempts: Int = 8,
) : ViewModel() {
    private data class Editor(
        val key: String = UUID.randomUUID().toString(),
        var productId: String? = null,
        var variantId: String? = null,
        var sizeId: Int = 0,
        var templateId: String? = null,
        var designId: String? = null,
        var baseVersion: Int = 0,
        var baseSelections: List<DesignSelection> = emptyList(),
        var selections: List<DesignSelection> = emptyList(),
        var zoneId: String? = null,
        var side: DesignSide = DesignSide.FRONT,
        var step: EditorStep = EditorStep.EDIT,
        var dirty: Boolean = false,
        var uncertain: Boolean = false,
        var openedFromLibrary: Boolean = false,
    )

    private data class PendingPhoto(
        val uri: String,
        val owner: String,
        val editorKey: String,
        val zoneId: String,
    )

    private val _uiState = MutableStateFlow(PersonalizationUiState())
    val uiState = _uiState.asStateFlow()
    private var owner: String? = savedState["personalization.owner"] ?: currentOwner()
    private var active: Boolean = savedState["personalization.open"] ?: false
    private var editor: Editor? = restoreEditor()
    private var visible = false
    private var generation = 0L
    private var readJob: Job? = null
    private var writeJob: Job? = null
    private var previewJob: Job? = null
    private var pendingPhoto: PendingPhoto? = null
    private var writesDraft = false
    private val geometries = mutableMapOf<String, ImageGeometry>()

    init {
        viewModelScope.launch {
            auth.sessionState.collect { session ->
                when (session) {
                    is SessionState.Authenticated -> {
                        if (owner != null && owner != currentOwner()) close()
                        owner = currentOwner()
                        if (active && visible) reload()
                    }
                    SessionState.Unauthenticated,
                    is SessionState.AccessDenied -> close()
                    else -> {
                        suspendOperations()
                        clearImageCache()
                        _uiState.value =
                            PersonalizationUiState(
                                editor = editor != null,
                                step = editor?.step ?: EditorStep.EDIT,
                                openedFromLibrary = editor?.openedFromLibrary == true,
                                loading = active,
                            )
                    }
                }
            }
        }
    }

    fun resumable(userId: String): Boolean =
        active && owner == userId.lowercase() && currentOwner() == owner

    fun openLibrary() {
        resetOperations()
        editor = null
        active = true
        owner = currentOwner()
        pendingPhoto = null
        persist()
        _uiState.value = PersonalizationUiState(loading = true)
        if (visible) reload()
    }

    fun beginNew(productId: String, variantId: String, sizeId: Int) {
        if (
            currentOwner() == null ||
                !validDesignId(productId) ||
                !validDesignId(variantId) ||
                sizeId !in 1..32767
        )
            return
        resetOperations()
        active = true
        owner = currentOwner()
        editor =
            Editor(
                productId = productId,
                variantId = variantId,
                sizeId = sizeId,
                step = EditorStep.CHOOSE_TEMPLATE,
                openedFromLibrary = false,
            )
        pendingPhoto = null
        persist()
        _uiState.value =
            PersonalizationUiState(
                editor = true,
                step = EditorStep.CHOOSE_TEMPLATE,
                openedFromLibrary = false,
                loading = true,
            )
        if (visible) reload()
    }

    fun openDesign(id: String) {
        if (currentOwner() == null || !validDesignId(id)) return
        resetOperations()
        active = true
        owner = currentOwner()
        editor = Editor(designId = id, step = EditorStep.EDIT, openedFromLibrary = true)
        pendingPhoto = null
        persist()
        _uiState.value =
            PersonalizationUiState(
                editor = true,
                step = EditorStep.EDIT,
                openedFromLibrary = true,
                loading = true,
            )
        if (visible) reload()
    }

    fun onVisible() {
        visible = true
        if (active && currentOwner() == owner) reload()
    }

    fun onHidden() {
        visible = false
        suspendOperations()
    }

    fun close() {
        resetOperations()
        editor = null
        pendingPhoto = null
        active = false
        owner = null
        geometries.clear()
        savedState
            .keys()
            .filter { it.startsWith("personalization.") }
            .forEach { savedState.remove<Any>(it) }
        _uiState.value = PersonalizationUiState()
        clearImageCache()
    }

    fun reload(discardChanges: Boolean = false) {
        if (!visible || !active || currentOwner() != owner || writeJob?.isActive == true) return
        if (discardChanges)
            editor?.let {
                it.dirty = false
                it.uncertain = false
                it.baseVersion = 0
                persist()
            }
        readJob?.cancel()
        previewJob?.cancel()
        val epoch = ++generation
        _uiState.update {
            it.copy(
                loading = true,
                error = null,
                notice = null,
                busy = false,
                uploading = false,
                pendingTemplateSwitchId = null,
            )
        }
        readJob = viewModelScope.launch {
            try {
                val context = editor
                if (context == null) {
                    val page = repository.designs().getOrThrow()
                    if (!current(epoch)) return@launch
                    requireOwned(page.items)
                    _uiState.value =
                        PersonalizationUiState(
                            designs = page.items,
                            designsCursor = page.nextCursor,
                        )
                    return@launch
                }
                var document: SavedDesign? = null
                var conflict = false
                context.designId?.let { id ->
                    val fetched = repository.design(id).getOrThrow().design
                    requireOwned(listOf(fetched))
                    if (!current(epoch, context)) return@launch
                    document = fetched
                    val matchesPending =
                        fetched.variantId == context.variantId &&
                            fetched.templateId == context.templateId &&
                            equivalentSelections(fetched.applications, context.selections)
                    if (
                        (!context.dirty && !context.uncertain) ||
                            (context.dirty && context.uncertain && matchesPending)
                    )
                        acceptDocument(context, fetched)
                    else
                        conflict =
                            fetched.version != context.baseVersion ||
                                fetched.variantId != context.variantId ||
                                fetched.templateId != context.templateId ||
                                !equivalentSelections(
                                    fetched.applications,
                                    context.baseSelections,
                                ) ||
                                fetched.status == DesignStatus.CONGELADO
                }

                var options: List<DesignTemplate> = emptyList()
                var template: DesignTemplate? = null
                var templateFailure: Throwable? = null

                if (context.designId == null) {
                    val productId = requireNotNull(context.productId)
                    val optionsResult = repository.templateOptions(productId, context.sizeId)
                    if (!current(epoch, context)) return@launch
                    val fetchedOptions = optionsResult.getOrNull()
                    if (fetchedOptions == null) {
                        templateFailure = optionsResult.exceptionOrNull()
                    } else if (fetchedOptions.isEmpty()) {
                        _uiState.value =
                            PersonalizationUiState(
                                editor = true,
                                step = EditorStep.EDIT,
                                openedFromLibrary = context.openedFromLibrary,
                                saved = document,
                                error = PersonalizationFailureReason.NOT_FOUND,
                            )
                        return@launch
                    } else {
                        if (
                            fetchedOptions.any {
                                it.productId != productId || it.sizeId != context.sizeId
                            }
                        )
                            throw PersonalizationFailure(
                                PersonalizationFailureReason.INVALID_RESPONSE,
                            )
                        options = fetchedOptions
                        val chosenId =
                            context.templateId?.takeIf { id -> options.any { it.id == id } }
                                ?: options.first().id
                        context.templateId = chosenId
                        template = options.first { it.id == chosenId }
                        if (options.size <= 1 && context.step == EditorStep.CHOOSE_TEMPLATE) {
                            context.step = EditorStep.EDIT
                        }
                    }
                } else {
                    val selectedTemplate = context.templateId
                    if (selectedTemplate == null) {
                        _uiState.value =
                            PersonalizationUiState(
                                editor = true,
                                step = EditorStep.EDIT,
                                openedFromLibrary = context.openedFromLibrary,
                                saved = document,
                                error = PersonalizationFailureReason.NOT_FOUND,
                            )
                        return@launch
                    }
                    val templateResult = repository.template(selectedTemplate)
                    if (!current(epoch, context)) return@launch
                    template = templateResult.getOrNull()
                    templateFailure = templateResult.exceptionOrNull()
                    if (template != null) {
                        if (context.productId != null && context.productId != template.productId)
                            throw PersonalizationFailure(
                                PersonalizationFailureReason.INVALID_RESPONSE,
                            )
                        if (context.sizeId != 0 && context.sizeId != template.sizeId)
                            throw PersonalizationFailure(
                                PersonalizationFailureReason.INVALID_RESPONSE,
                            )
                        context.productId = template.productId
                        context.sizeId = template.sizeId
                        if (document?.status != DesignStatus.CONGELADO) {
                            val opts =
                                repository
                                    .templateOptions(template.productId, template.sizeId)
                                    .getOrNull()
                            if (!current(epoch, context)) return@launch
                            if (opts != null && opts.isNotEmpty()) options = opts
                        }
                    }
                    if (context.step == EditorStep.CHOOSE_TEMPLATE) context.step = EditorStep.EDIT
                }

                val printsResult = repository.prints()
                val prints = printsResult.getOrNull()
                if (!current(epoch, context)) return@launch
                var geometryError: Throwable? = null
                if (template?.active == true && document?.status != DesignStatus.CONGELADO) {
                    for (selection in context.selections) {
                        val key = selection.fileId ?: selection.printVersionId ?: continue
                        if (key in geometries) continue
                        val result = repository.sourceGeometry(selection)
                        if (!current(epoch, context)) return@launch
                        result.onSuccess { geometries[key] = it }.onFailure { geometryError = it }
                    }
                    if (context.dirty && !conflict && !context.uncertain) {
                        context.selections =
                            context.selections.map { selection ->
                                val transform = selection.transform ?: return@map selection
                                val geometry =
                                    geometries[selection.fileId ?: selection.printVersionId]
                                        ?: return@map selection
                                if (ImageTransformGeometry.matchesAspectRatio(transform, geometry))
                                    return@map selection
                                val zone =
                                    template.zones.find { it.id == selection.zoneId }
                                        ?: return@map selection
                                val size =
                                    zone.sizes.find { it.id == selection.zoneSizeId }
                                        ?: return@map selection
                                selection.copy(
                                    transform =
                                        ImageTransformGeometry.scaleBy(
                                            transform,
                                            1.0,
                                            zone,
                                            size,
                                            geometry,
                                        ),
                                )
                            }
                    }
                }

                if (template != null) {
                    context.productId = template.productId
                    context.sizeId = template.sizeId
                    if (context.zoneId == null || template.zones.none { it.id == context.zoneId })
                        context.zoneId = template.zones.firstOrNull()?.id
                    template.zones.find { it.id == context.zoneId }?.let { context.side = it.side }
                }

                persist()
                val headers = options.map(DesignTemplate::header)
                _uiState.value =
                    PersonalizationUiState(
                        editor = true,
                        step = context.step,
                        openedFromLibrary = context.openedFromLibrary,
                        templateOptions = options,
                        template = template,
                        templates = headers,
                        saved = document,
                        selections = context.selections,
                        imageGeometries = geometries.toMap(),
                        selectedZoneId = context.zoneId,
                        side = context.side,
                        dirty = context.dirty,
                        conflict = conflict,
                        uncertain = context.uncertain,
                        prints = prints?.items.orEmpty(),
                        printsCursor = prints?.nextCursor,
                        error =
                            if (template == null) failure(templateFailure)
                            else (geometryError ?: printsResult.exceptionOrNull())?.let(::failure),
                        notice = if (context.uncertain) PersonalizationNotice.UNCERTAIN else null,
                    )
                if (!context.dirty && !context.uncertain && document != null) {
                    checkPreviews()
                    analyze()
                }
                drainPhoto()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (current(epoch))
                    _uiState.update { it.copy(loading = false, error = failure(error)) }
            }
        }
    }

    fun selectTemplate(id: String) {
        val context = editor ?: return
        val state = _uiState.value
        if (!state.editable) return
        val target = state.templateOptions.find { it.id == id } ?: return
        if (target.id == state.template?.id) return
        if (context.selections.isNotEmpty() && state.step != EditorStep.CHOOSE_TEMPLATE) {
            _uiState.update { it.copy(pendingTemplateSwitchId = id) }
            return
        }
        applyTemplateSwitch(context, target, clearSelections = false)
    }

    fun confirmTemplateSwitch() {
        val context = editor ?: return
        val state = _uiState.value
        val targetId = state.pendingTemplateSwitchId ?: return
        val target = state.templateOptions.find { it.id == targetId } ?: return
        if (!state.editable) return
        applyTemplateSwitch(context, target, clearSelections = true)
    }

    fun cancelTemplateSwitch() {
        _uiState.update { it.copy(pendingTemplateSwitchId = null) }
    }

    private fun applyTemplateSwitch(
        context: Editor,
        target: DesignTemplate,
        clearSelections: Boolean,
    ) {
        previewJob?.cancel()
        context.templateId = target.id
        if (clearSelections) {
            context.selections = emptyList()
            context.dirty = context.designId != null
        }
        val nextZone =
            target.zones.firstOrNull { it.side == context.side } ?: target.zones.firstOrNull()
        context.zoneId = nextZone?.id
        context.side = nextZone?.side ?: DesignSide.FRONT
        persist()
        _uiState.update {
            it.copy(
                template = target,
                pendingTemplateSwitchId = null,
                selections = context.selections,
                selectedZoneId = context.zoneId,
                side = context.side,
                dirty = context.dirty,
                previews = null,
                previewChecking = false,
                analysis = null,
                error = null,
                notice = null,
            )
        }
    }

    fun enterEditor() {
        val context = editor ?: return
        if (_uiState.value.template == null || _uiState.value.loading) return
        context.step = EditorStep.EDIT
        persist()
        _uiState.update { it.copy(step = EditorStep.EDIT, error = null, notice = null) }
    }

    fun openReview() {
        val context = editor ?: return
        if (!_uiState.value.canReview) return
        context.step = EditorStep.REVIEW
        persist()
        _uiState.update { it.copy(step = EditorStep.REVIEW, error = null, notice = null) }
    }

    fun backFromReview() {
        val context = editor ?: return
        context.step = EditorStep.EDIT
        persist()
        _uiState.update { it.copy(step = EditorStep.EDIT) }
    }

    fun backToTemplateChooser(): Boolean {
        val context = editor ?: return false
        val state = _uiState.value
        if (
            state.step == EditorStep.EDIT &&
                state.templateOptions.size > 1 &&
                context.designId == null &&
                !context.openedFromLibrary
        ) {
            context.step = EditorStep.CHOOSE_TEMPLATE
            persist()
            _uiState.update { it.copy(step = EditorStep.CHOOSE_TEMPLATE, error = null) }
            return true
        }
        return false
    }

    fun selectSide(side: DesignSide) {
        val context = editor ?: return
        if (_uiState.value.busy) return
        context.side = side
        context.zoneId = _uiState.value.template?.zones?.firstOrNull { it.side == side }?.id
        _uiState.update { it.copy(side = side, selectedZoneId = context.zoneId) }
        persist()
    }

    fun selectZone(id: String) {
        val context = editor ?: return
        val zone = _uiState.value.template?.zones?.find { it.id == id } ?: return
        if (_uiState.value.busy) return
        context.zoneId = id
        context.side = zone.side
        _uiState.update { it.copy(selectedZoneId = id, side = zone.side) }
        persist()
    }

    fun choosePrint(print: PrintArtwork) {
        val zone = _uiState.value.selectedZone ?: return
        val size =
            _uiState.value.selectedApplication?.zoneSizeId?.takeIf { id ->
                zone.sizes.any { it.id == id }
            } ?: zone.defaultSize?.id ?: return
        val sizeObj = zone.sizes.find { it.id == size } ?: zone.defaultSize
        if (!_uiState.value.editable) return
        val context = editor ?: return
        val epoch = generation
        val selection = DesignSelection(zone.id, size, printVersionId = print.versionId)
        _uiState.update { it.copy(busy = true, error = null) }
        writesDraft = false
        writeJob = viewModelScope.launch {
            placeSource(context, epoch, selection, zone, sizeObj)
        }
    }

    private suspend fun placeSource(
        context: Editor,
        epoch: Long,
        selection: DesignSelection,
        zone: PrintZone,
        size: ZoneSize?,
    ) {
        val key = requireNotNull(selection.fileId ?: selection.printVersionId)
        context.zoneId = zone.id
        context.selections = context.selections.filterNot { it.zoneId == zone.id } + selection
        changed(context)
        val result =
            geometries[key]?.let { Result.success(it) } ?: repository.sourceGeometry(selection)
        if (!current(epoch, context)) return
        val geometry = result.getOrNull()
        val transform = geometry?.let {
            geometries[key] = it
            ImageTransformGeometry.initialTransform(zone, size, it)
        }
        _uiState.update { it.copy(busy = false, uploading = false) }
        changeSelection(selection.copy(transform = transform))
        result.exceptionOrNull()?.let { error ->
            _uiState.update { it.copy(error = failure(error)) }
        }
    }

    fun chooseSize(id: String) {
        val application = _uiState.value.selectedApplication ?: return
        if (_uiState.value.selectedZone?.sizes?.none { it.id == id } != false) return
        changeSelection(application.copy(zoneSizeId = id))
    }

    fun applySizePreset(preset: TransformSizePreset) {
        val state = _uiState.value
        val zone = state.selectedZone ?: return
        val app = state.selectedApplication ?: return
        if (!state.editable) return
        val sizeObj = zone.sizes.find { it.id == app.zoneSizeId } ?: zone.defaultSize
        val next =
            ImageTransformGeometry.applyPreset(
                current = state.selectedTransform,
                preset = preset,
                zone = zone,
                size = sizeObj,
                geometry = state.selectedGeometry ?: return,
            )
        changeSelection(app.copy(transform = next))
    }

    fun scaleSelectedBy(factor: Double) {
        val state = _uiState.value
        val zone = state.selectedZone ?: return
        val app = state.selectedApplication ?: return
        val current = state.selectedTransform ?: return
        if (!state.editable) return
        val sizeObj = zone.sizes.find { it.id == app.zoneSizeId } ?: zone.defaultSize
        val next =
            ImageTransformGeometry.scaleBy(
                current = current,
                factor = factor,
                zone = zone,
                size = sizeObj,
                geometry = state.selectedGeometry ?: return,
            )
        if (next != app.transform) changeSelection(app.copy(transform = next))
    }

    fun moveSelectedBy(dxMm: Double, dyMm: Double) {
        val state = _uiState.value
        val zone = state.selectedZone ?: return
        val app = state.selectedApplication ?: return
        if (state.selectedGeometry == null) return
        val current = state.selectedTransform ?: return
        if (!state.editable) return
        val sizeObj = zone.sizes.find { it.id == app.zoneSizeId } ?: zone.defaultSize
        val next = ImageTransformGeometry.moveBy(current, dxMm, dyMm, zone, sizeObj)
        if (next != app.transform) changeSelection(app.copy(transform = next))
    }

    fun centerSelected() {
        val state = _uiState.value
        val zone = state.selectedZone ?: return
        val app = state.selectedApplication ?: return
        if (state.selectedGeometry == null) return
        val current = state.selectedTransform ?: return
        if (!state.editable) return
        val sizeObj = zone.sizes.find { it.id == app.zoneSizeId } ?: zone.defaultSize
        val next = ImageTransformGeometry.centerInZone(current, zone, sizeObj)
        if (next != app.transform) changeSelection(app.copy(transform = next))
    }

    fun rotateSelectedBy(deltaDegrees: Double) {
        val state = _uiState.value
        val zone = state.selectedZone ?: return
        val app = state.selectedApplication ?: return
        if (state.selectedGeometry == null) return
        val current = state.selectedTransform ?: return
        if (!state.editable) return
        val sizeObj = zone.sizes.find { it.id == app.zoneSizeId } ?: zone.defaultSize
        val next = ImageTransformGeometry.rotateBy(current, deltaDegrees, zone, sizeObj)
        if (next == current && deltaDegrees != 0.0) {
            _uiState.update { it.copy(notice = PersonalizationNotice.ROTATION_BLOCKED) }
            return
        }
        if (next != app.transform) changeSelection(app.copy(transform = next))
    }

    fun updateSelectedTransform(transform: ImageTransform) {
        val state = _uiState.value
        val zone = state.selectedZone ?: return
        val app = state.selectedApplication ?: return
        if (!state.editable) return
        val sizeObj = zone.sizes.find { it.id == app.zoneSizeId } ?: zone.defaultSize
        val normalized = transform.normalized()
        if (!ImageTransformGeometry.fitsInZone(normalized, zone, sizeObj, tolerance = 0.0)) return
        val geometry = state.selectedGeometry ?: return
        if (!ImageTransformGeometry.matchesAspectRatio(normalized, geometry)) return
        if (normalized != app.transform) changeSelection(app.copy(transform = normalized))
    }

    fun removeSelection() {
        val context = editor ?: return
        if (!_uiState.value.editable) return
        context.selections = context.selections.filterNot { it.zoneId == context.zoneId }
        changed(context)
    }

    fun move(fromZone: String, toZone: String) {
        val context = editor ?: return
        if (!_uiState.value.editable) return
        val target = _uiState.value.template?.zones?.find { it.id == toZone } ?: return
        val sourceApp = context.selections.find { it.zoneId == fromZone }
        val sourceKey = sourceApp?.fileId ?: sourceApp?.printVersionId
        val geometry = sourceKey?.let { geometries[it] }
        if (sourceApp?.transform != null && geometry == null) return
        val moved = moveSelection(context.selections, fromZone, target, geometry)
        if (moved == null) {
            _uiState.update { it.copy(notice = PersonalizationNotice.OCCUPIED_ZONE) }
            return
        }
        context.selections = moved
        context.zoneId = target.id
        context.side = target.side
        changed(context)
    }

    private fun changeSelection(selection: DesignSelection) {
        val context = editor ?: return
        if (!_uiState.value.editable) return
        context.selections =
            context.selections.filterNot { it.zoneId == selection.zoneId } + selection.normalized()
        changed(context)
    }

    private fun changed(context: Editor) {
        previewJob?.cancel()
        context.dirty = true
        persist()
        _uiState.update {
            it.copy(
                selections = context.selections,
                imageGeometries = geometries.toMap(),
                dirty = true,
                selectedZoneId = context.zoneId,
                side = context.side,
                previews = null,
                previewChecking = false,
                analysis = null,
                error = null,
                notice = null,
            )
        }
    }

    fun beginPhotoPick(): Boolean {
        val context = editor ?: return false
        val zone = _uiState.value.selectedZone ?: return false
        if (!_uiState.value.editable || zone.sizes.isEmpty()) return false
        savedState["personalization.pickerKey"] = context.key
        savedState["personalization.pickerOwner"] = owner
        savedState["personalization.pickerZone"] = zone.id
        return true
    }

    fun onPhotoPicked(uri: String?) {
        val context = editor
        val key = savedState.get<String>("personalization.pickerKey")
        val pickedOwner = savedState.get<String>("personalization.pickerOwner")
        val zone = savedState.get<String>("personalization.pickerZone")
        for (field in listOf("pickerKey", "pickerOwner", "pickerZone")) savedState.remove<Any>(
            "personalization." + field,
        )
        if (
            uri == null ||
                context == null ||
                key != context.key ||
                pickedOwner != owner ||
                zone == null
        )
            return
        pendingPhoto = PendingPhoto(uri, requireNotNull(owner), key, zone)
        drainPhoto()
    }

    private fun drainPhoto() {
        val picked = pendingPhoto ?: return
        val context = editor ?: return
        if (
            !visible ||
                currentOwner() != picked.owner ||
                owner != picked.owner ||
                context.key != picked.editorKey ||
                !_uiState.value.editable
        )
            return
        val zone = _uiState.value.template?.zones?.find { it.id == picked.zoneId } ?: return
        val size = zone.defaultSize ?: return
        pendingPhoto = null
        val epoch = ++generation
        writesDraft = false
        previewJob?.cancel()
        _uiState.update {
            it.copy(
                busy = true,
                uploading = true,
                previewChecking = false,
                error = null,
                notice = null,
            )
        }
        writeJob = viewModelScope.launch {
            try {
                val image = imageReader.read(picked.uri).getOrThrow()
                val uploaded = repository.upload(image).getOrThrow()
                if (!current(epoch, context)) return@launch
                if (uploaded.ownerId != owner)
                    throw PersonalizationFailure(PersonalizationFailureReason.INVALID_RESPONSE)
                placeSource(
                    context,
                    epoch,
                    DesignSelection(zone.id, size.id, fileId = uploaded.id),
                    zone,
                    size,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (current(epoch, context))
                    _uiState.update {
                        it.copy(busy = false, uploading = false, error = failure(error))
                    }
            }
        }
    }

    fun save() {
        val context = editor ?: return
        if (!_uiState.value.canSave) return
        for (selection in context.selections) {
            val transform = selection.transform ?: continue
            val geometry = geometries[selection.fileId ?: selection.printVersionId]
            if (
                geometry == null || !ImageTransformGeometry.matchesAspectRatio(transform, geometry)
            ) {
                _uiState.update {
                    it.copy(
                        error =
                            if (geometry == null) PersonalizationFailureReason.UNAVAILABLE
                            else PersonalizationFailureReason.IMAGE_ASPECT_RATIO_MISMATCH,
                    )
                }
                return
            }
        }
        val content =
            DesignContent(
                requireNotNull(context.variantId),
                requireNotNull(context.templateId),
                context.selections,
            )
        val epoch = ++generation
        readJob?.cancel()
        previewJob?.cancel()
        writesDraft = true
        _uiState.update {
            it.copy(busy = true, error = null, notice = null, previewChecking = false)
        }
        writeJob = viewModelScope.launch {
            try {
                val id = context.designId
                val response =
                    if (id == null) repository.create(content).getOrThrow()
                    else {
                        val latest = repository.design(id).getOrThrow()
                        requireOwned(listOf(latest.design))
                        if (latest.design.status == DesignStatus.CONGELADO)
                            throw PersonalizationFailure(PersonalizationFailureReason.FROZEN)
                        if (
                            latest.design.version != context.baseVersion ||
                                latest.design.variantId != context.variantId ||
                                latest.design.templateId != context.templateId ||
                                !equivalentSelections(
                                    latest.design.applications,
                                    context.baseSelections,
                                )
                        )
                            throw PersonalizationFailure(PersonalizationFailureReason.CONFLICT)
                        repository.replace(id, latest.etag, content).getOrThrow()
                    }
                requireOwned(listOf(response.design))
                if (!current(epoch, context)) return@launch
                acceptDocument(context, response.design)
                persist()
                _uiState.update {
                    it.copy(
                        busy = false,
                        saved = response.design,
                        selections = context.selections,
                        dirty = false,
                        uncertain = false,
                        conflict = false,
                        analysis = null,
                        notice = PersonalizationNotice.SAVED,
                    )
                }
                checkPreviews()
                analyze()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (current(epoch, context)) {
                    val reason = failure(error)
                    context.uncertain =
                        reason in
                            setOf(
                                PersonalizationFailureReason.NETWORK,
                                PersonalizationFailureReason.UNAVAILABLE,
                                PersonalizationFailureReason.INVALID_RESPONSE,
                            )
                    persist()
                    _uiState.update {
                        it.copy(
                            busy = false,
                            conflict =
                                reason in
                                    setOf(
                                        PersonalizationFailureReason.CONFLICT,
                                        PersonalizationFailureReason.FROZEN,
                                    ),
                            uncertain = context.uncertain,
                            error = reason,
                            notice =
                                if (context.uncertain) PersonalizationNotice.UNCERTAIN else null,
                        )
                    }
                }
            }
        }
    }

    fun copyDesign() {
        val context = editor ?: return
        val id = context.designId ?: return
        if (_uiState.value.busy || context.dirty || _uiState.value.conflict || context.uncertain)
            return
        val epoch = ++generation
        previewJob?.cancel()
        writesDraft = true
        _uiState.update { it.copy(busy = true, error = null) }
        writeJob = viewModelScope.launch {
            try {
                val copy = repository.copy(id).getOrThrow().design
                requireOwned(listOf(copy))
                if (!current(epoch, context)) return@launch
                acceptDocument(context, copy)
                writesDraft = false
                persist()
                var template = _uiState.value.template
                if (template?.id != copy.templateId) {
                    context.productId = null
                    context.sizeId = 0
                    template = repository.template(copy.templateId).getOrNull()
                    if (!current(epoch, context)) return@launch
                    template?.let {
                        context.productId = it.productId
                        context.sizeId = it.sizeId
                    }
                    context.zoneId = template?.zones?.firstOrNull()?.id
                    template
                        ?.zones
                        ?.find { it.id == context.zoneId }
                        ?.let { context.side = it.side }
                }
                val options =
                    template?.let {
                        repository.templateOptions(it.productId, it.sizeId).getOrNull()
                    } ?: _uiState.value.templateOptions
                if (!current(epoch, context)) return@launch
                persist()
                _uiState.update {
                    it.copy(
                        busy = false,
                        step = EditorStep.EDIT,
                        saved = copy,
                        templateOptions = options,
                        templates = options.map(DesignTemplate::header),
                        template = template,
                        selectedZoneId = context.zoneId,
                        side = context.side,
                        error =
                            if (template == null) PersonalizationFailureReason.NOT_FOUND else null,
                        selections = copy.applications,
                        dirty = false,
                        conflict = false,
                        uncertain = false,
                        previews = null,
                        analysis = null,
                        notice = PersonalizationNotice.COPIED,
                    )
                }
                checkPreviews()
                analyze()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (current(epoch, context)) {
                    val reason = failure(error)
                    context.uncertain =
                        reason in
                            setOf(
                                PersonalizationFailureReason.NETWORK,
                                PersonalizationFailureReason.UNAVAILABLE,
                                PersonalizationFailureReason.INVALID_RESPONSE,
                            )
                    persist()
                    _uiState.update {
                        it.copy(
                            busy = false,
                            error = reason,
                            uncertain = context.uncertain,
                            notice =
                                if (context.uncertain) PersonalizationNotice.UNCERTAIN else null,
                        )
                    }
                }
            }
        }
    }

    fun analyze() {
        val context = editor ?: return
        val id = context.designId ?: return
        if (
            _uiState.value.busy ||
                context.dirty ||
                context.uncertain ||
                _uiState.value.conflict ||
                _uiState.value.template == null
        )
            return
        val epoch = generation
        writesDraft = false
        _uiState.update { it.copy(busy = true, error = null) }
        writeJob = viewModelScope.launch {
            val result = repository.analyze(id)
            if (!current(epoch, context)) return@launch
            val analysis = result.getOrNull()
            if (analysis != null && analysis.version == context.baseVersion) {
                analysis.applications.forEach { app ->
                    val key = app.fileId ?: app.printVersionId
                    val geo = app.geometry()
                    if (key != null && geo != null) geometries[key] = geo
                }
            }
            _uiState.update {
                it.copy(
                    busy = false,
                    imageGeometries = geometries.toMap(),
                    analysis = analysis?.takeIf { it.version == context.baseVersion },
                    error =
                        if (analysis != null && analysis.version != context.baseVersion)
                            PersonalizationFailureReason.CONFLICT
                        else result.exceptionOrNull()?.let(::failure),
                )
            }
        }
    }

    fun checkPreviews() {
        val context = editor ?: return
        val id = context.designId ?: return
        if (!visible || context.dirty || context.uncertain || previewJob?.isActive == true) return
        val epoch = generation
        _uiState.update {
            it.copy(
                previewChecking = true,
                notice =
                    it.notice.takeUnless { notice ->
                        notice == PersonalizationNotice.PREVIEW_PENDING
                    },
            )
        }
        previewJob = viewModelScope.launch {
            repeat(previewAttempts) {
                val result = repository.previews(id)
                if (!current(epoch, context) || context.dirty) return@launch
                val previews = result.getOrNull()
                if (previews == null) {
                    _uiState.update {
                        it.copy(previewChecking = false, error = failure(result.exceptionOrNull()))
                    }
                    return@launch
                }
                if (previews.version != context.baseVersion) {
                    _uiState.update {
                        it.copy(
                            previewChecking = false,
                            conflict = true,
                            error = PersonalizationFailureReason.CONFLICT,
                        )
                    }
                    return@launch
                }
                _uiState.update { it.copy(previews = previews) }
                if (previews.ready) {
                    _uiState.update { it.copy(previewChecking = false) }
                    return@launch
                }
                delay(previewIntervalMillis)
            }
            if (current(epoch, context))
                _uiState.update {
                    it.copy(previewChecking = false, notice = PersonalizationNotice.PREVIEW_PENDING)
                }
        }
    }

    fun loadMoreTemplates() {
        // Fixed template options are returned in full by /api/v1/template-options.
    }

    fun loadMoreDesigns() = more(false)

    fun loadMorePrints() = more(true)

    private fun more(prints: Boolean) {
        val cursor = if (prints) _uiState.value.printsCursor else _uiState.value.designsCursor
        if (
            cursor == null ||
                _uiState.value.busy ||
                _uiState.value.loading ||
                currentOwner() != owner
        )
            return
        val epoch = generation
        writesDraft = false
        _uiState.update { it.copy(busy = true, error = null) }
        readJob = viewModelScope.launch {
            if (prints) {
                val result = repository.prints(cursor)
                if (!current(epoch)) return@launch
                result.fold(
                    onSuccess = { page ->
                        _uiState.update {
                            it.copy(
                                busy = false,
                                imageGeometries = geometries.toMap(),
                                prints = (it.prints + page.items).distinctBy { p -> p.id },
                                printsCursor = page.nextCursor,
                            )
                        }
                    },
                    onFailure = { error ->
                        _uiState.update { it.copy(busy = false, error = failure(error)) }
                    },
                )
            } else {
                val result =
                    repository.designs(cursor).mapCatching { page ->
                        requireOwned(page.items)
                        page
                    }
                if (!current(epoch)) return@launch
                result.fold(
                    onSuccess = { page ->
                        requireOwned(page.items)
                        _uiState.update {
                            it.copy(
                                busy = false,
                                designs = (it.designs + page.items).distinctBy { d -> d.id },
                                designsCursor = page.nextCursor,
                            )
                        }
                    },
                    onFailure = { error ->
                        _uiState.update { it.copy(busy = false, error = failure(error)) }
                    },
                )
            }
        }
    }

    suspend fun resolveArtwork(selection: DesignSelection): Result<SignedDesignImage> {
        if (owner == null || currentOwner() != owner)
            return Result.failure(PersonalizationFailure(PersonalizationFailureReason.SESSION))
        selection.fileId?.let {
            return repository.fileImage(it)
        }
        val print =
            _uiState.value.prints.find { it.versionId == selection.printVersionId }
                ?: return Result.failure(
                    PersonalizationFailure(PersonalizationFailureReason.NOT_FOUND),
                )
        return repository.printImage(print)
    }

    suspend fun resolvePrint(print: PrintArtwork) =
        if (owner != null && currentOwner() == owner) repository.printImage(print)
        else Result.failure(PersonalizationFailure(PersonalizationFailureReason.SESSION))

    suspend fun resolvePreview(designId: String, side: DesignSide, expectedId: String) =
        if (owner != null && currentOwner() == owner)
            repository.previewImage(designId, side, expectedId)
        else Result.failure(PersonalizationFailure(PersonalizationFailureReason.SESSION))

    private fun acceptDocument(context: Editor, document: SavedDesign) {
        context.designId = document.id
        context.variantId = document.variantId
        context.templateId = document.templateId
        context.baseVersion = document.version
        context.baseSelections = document.applications.map(DesignSelection::normalized)
        context.selections = document.applications.map(DesignSelection::normalized)
        context.dirty = false
        context.uncertain = false
    }

    private fun requireOwned(designs: List<SavedDesign>) {
        if (designs.any { it.ownerId != owner })
            throw PersonalizationFailure(PersonalizationFailureReason.INVALID_RESPONSE)
    }

    private fun currentOwner() =
        (auth.sessionState.value as? SessionState.Authenticated)?.identity?.userId?.lowercase()

    private fun current(epoch: Long, context: Editor? = editor) =
        visible &&
            active &&
            epoch == generation &&
            currentOwner() == owner &&
            (context == null || editor?.key == context.key)

    private fun failure(error: Throwable?) =
        (error as? PersonalizationFailure)?.reason ?: PersonalizationFailureReason.UNAVAILABLE

    private fun resetOperations() {
        writesDraft = false
        generation++
        readJob?.cancel()
        writeJob?.cancel()
        previewJob?.cancel()
    }

    private fun suspendOperations() {
        if (writesDraft && writeJob?.isActive == true) editor?.uncertain = true
        resetOperations()
        persist()
    }

    private fun persist() {
        savedState["personalization.owner"] = owner
        savedState["personalization.open"] = active
        val c = editor
        savedState["personalization.editor"] = c != null
        if (c == null) {
            savedState
                .keys()
                .filter { it.startsWith("personalization.e.") }
                .forEach { savedState.remove<Any>(it) }
            return
        }
        savedState["personalization.e.key"] = c.key
        savedState["personalization.e.product"] = c.productId
        savedState["personalization.e.variant"] = c.variantId
        savedState["personalization.e.size"] = c.sizeId
        savedState["personalization.e.template"] = c.templateId
        savedState["personalization.e.design"] = c.designId
        savedState["personalization.e.version"] = c.baseVersion
        savedState["personalization.e.zone"] = c.zoneId
        savedState["personalization.e.side"] = c.side.name
        savedState["personalization.e.step"] = c.step.name
        savedState["personalization.e.dirty"] = c.dirty
        savedState["personalization.e.uncertain"] = c.uncertain
        savedState["personalization.e.fromLibrary"] = c.openedFromLibrary
        savedState["personalization.e.selections"] = encode(c.selections)
        savedState["personalization.e.base"] = encode(c.baseSelections)
    }

    private fun encode(values: List<DesignSelection>) =
        ArrayList(
            values.map { s ->
                val base =
                    s.zoneId +
                        "|" +
                        s.zoneSizeId +
                        "|" +
                        (s.fileId ?: "-") +
                        "|" +
                        (s.printVersionId ?: "-")
                val t = s.transform?.normalized()
                if (t == null) base
                else
                    base +
                        "|" +
                        ImageTransformGeometry.formatMm(t.centerXmm) +
                        "," +
                        ImageTransformGeometry.formatMm(t.centerYmm) +
                        "," +
                        ImageTransformGeometry.formatMm(t.widthMm) +
                        "," +
                        ImageTransformGeometry.formatMm(t.heightMm) +
                        "," +
                        ImageTransformGeometry.formatMm(t.rotationDegrees)
            },
        )

    private fun decode(key: String): List<DesignSelection> =
        savedState.get<ArrayList<String>>(key).orEmpty().take(20).map { row ->
            val parts = row.split('|')
            require(parts.size in 4..5 && validDesignId(parts[0]) && validDesignId(parts[1]))
            val file = parts[2].takeUnless { it == "-" }?.also { require(validDesignId(it)) }
            val print = parts[3].takeUnless { it == "-" }?.also { require(validDesignId(it)) }
            require((file == null) != (print == null))
            val transform =
                if (parts.size == 5) {
                    val nums = parts[4].split(',')
                    require(nums.size == 5)
                    ImageTransform(
                            BigDecimal(nums[0]),
                            BigDecimal(nums[1]),
                            BigDecimal(nums[2]),
                            BigDecimal(nums[3]),
                            BigDecimal(nums[4]),
                        )
                        .normalized()
                } else null
            DesignSelection(parts[0], parts[1], file, print, transform)
        }

    private fun restoreEditor(): Editor? =
        try {
            if (savedState.get<Boolean>("personalization.editor") != true) null
            else
                Editor(
                    key =
                        savedState.get<String>("personalization.e.key")
                            ?: UUID.randomUUID().toString(),
                    productId = savedState["personalization.e.product"],
                    variantId = savedState["personalization.e.variant"],
                    sizeId = savedState["personalization.e.size"] ?: 0,
                    templateId = savedState["personalization.e.template"],
                    designId = savedState["personalization.e.design"],
                    baseVersion = savedState["personalization.e.version"] ?: 0,
                    selections = decode("personalization.e.selections"),
                    baseSelections = decode("personalization.e.base"),
                    zoneId = savedState["personalization.e.zone"],
                    side =
                        DesignSide.valueOf(
                            savedState.get<String>("personalization.e.side") ?: "FRONT",
                        ),
                    step =
                        EditorStep.valueOf(
                            savedState.get<String>("personalization.e.step") ?: "EDIT",
                        ),
                    dirty = savedState["personalization.e.dirty"] ?: false,
                    uncertain = savedState["personalization.e.uncertain"] ?: false,
                    openedFromLibrary = savedState["personalization.e.fromLibrary"] ?: false,
                )
        } catch (_: IllegalArgumentException) {
            null
        }
}
