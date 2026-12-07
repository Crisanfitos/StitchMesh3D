package com.crisanfitos.stitchmesh3d.ui.workspace

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.crisanfitos.stitchmesh3d.core.engine.model.StitchType
import com.crisanfitos.stitchmesh3d.core.engine.parser.CrochetParser
import com.crisanfitos.stitchmesh3d.core.engine.validator.ArithmeticValidator
import com.crisanfitos.stitchmesh3d.core.gauge.model.YarnGaugeStandard
import com.crisanfitos.stitchmesh3d.core.gauge.model.YarnWeightCategory
import com.crisanfitos.stitchmesh3d.core.geometry.AdaptiveTessellator
import com.crisanfitos.stitchmesh3d.core.geometry.PlanarMeshGenerator
import com.crisanfitos.stitchmesh3d.core.geometry.ProceduralYarnLoopInstancer
import com.crisanfitos.stitchmesh3d.core.geometry.RingProfile
import com.crisanfitos.stitchmesh3d.core.geometry.RingProfileGenerator
import com.crisanfitos.stitchmesh3d.core.geometry.StuffingInflationFilter
import com.crisanfitos.stitchmesh3d.domain.model.PartTopologyType
import com.crisanfitos.stitchmesh3d.domain.model.PatternRound
import com.crisanfitos.stitchmesh3d.domain.model.Project
import com.crisanfitos.stitchmesh3d.domain.model.ProjectPart
import com.crisanfitos.stitchmesh3d.domain.repository.ProjectRepository
import com.crisanfitos.stitchmesh3d.data.sync.SyncEngine
import com.crisanfitos.stitchmesh3d.ui.dashboard.components.LinterValidationStatus
import com.crisanfitos.stitchmesh3d.ui.workspace.components.RoundItemUiModel
import com.crisanfitos.stitchmesh3d.ui.workspace.keyboard.CrochetTokenFormatter
import com.crisanfitos.stitchmesh3d.di.DefaultDispatcher
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject

/**
 * ViewModel del espacio de trabajo CAD de StitchMesh 3D.
 * Implementa el patrón MVI / UDF conforme a app_flow_navigation.md (§2) y SM-029/SM-080.
 *
 * Responsabilidades:
 * - Persistencia local reactiva y atómica respaldada por Room ([ProjectRepository]).
 * - Ciclo reactivo: Carga -> Parsing -> Validación Aritmética -> Teselación 3D en Dispatchers.Default (RND-2).
 * - Congelamiento de geometría 3D ante erratas sintácticas/aritméticas, preservando la última malla válida.
 * - Regeneración inmediata y continua de la malla 3D cuando el patrón vuelve a ser válido (RF-3.5).
 * - Selección de fila activa y formateo de tokens para el teclado contextual de crochet (SM-030).
 */
@HiltViewModel
class WorkspaceViewModel @Inject constructor(
    @param:DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher,
    private val projectRepository: ProjectRepository? = null,
    private val syncEngine: SyncEngine? = null
) : ViewModel() {

    constructor() : this(Dispatchers.Default, null, null)
    constructor(projectRepository: ProjectRepository) : this(Dispatchers.Default, projectRepository, null)
    constructor(projectRepository: ProjectRepository?, syncEngine: SyncEngine?) : this(Dispatchers.Default, projectRepository, syncEngine)

    private val _state = MutableStateFlow(WorkspaceState())
    val state: StateFlow<WorkspaceState> = _state.asStateFlow()

    private val _effects = MutableSharedFlow<WorkspaceEffect>()
    val effects: SharedFlow<WorkspaceEffect> = _effects.asSharedFlow()

    init {
        // Inicializar la geometría con las vueltas predeterminadas y publicar snapshot inicial en el store compartido (SM-075)
        publishCurrentSessionSnapshot()
        recalculateAndRebuildMesh(_state.value.rounds)

        // Observar estado reactivo de sincronización en la nube (SM-089)
        if (syncEngine != null) {
            viewModelScope.launch {
                syncEngine.syncStatus.collect { status ->
                    _state.update { it.copy(syncStatus = status) }
                }
            }
        }
    }

    private fun publishCurrentSessionSnapshot(stateSnapshot: WorkspaceState = _state.value) {
        ProjectPartsSessionStore.publishFromWorkbench(
            projectId = stateSnapshot.projectId,
            projectTitle = stateSnapshot.projectTitle,
            parts = stateSnapshot.parts,
            roundsByPartId = stateSnapshot.roundsByPartId
        )
        persistProjectStateToRoom(stateSnapshot)
    }

    private fun persistProjectStateToRoom(stateSnapshot: WorkspaceState) {
        val repo = projectRepository ?: return
        viewModelScope.launch(defaultDispatcher) {
            try {
                val existing = repo.getProjectById(stateSnapshot.projectId)
                val existingPartsById = existing?.parts?.associateBy { it.id }.orEmpty()
                val sessionTransforms = ProjectPartsSessionStore
                    .getSnapshot(stateSnapshot.projectId)
                    ?.transformsByPartId
                    .orEmpty()
                val now = System.currentTimeMillis()
                val partsToPersist = stateSnapshot.parts.mapIndexed { idx, p ->
                    val existingPart = existingPartsById[p.id]
                    val sessionTransform = sessionTransforms[p.id]
                    val rounds = stateSnapshot.roundsByPartId[p.id]?.mapIndexed { rIdx, r ->
                        PatternRound(
                            id = if (r.id.isNotBlank()) r.id else UUID.randomUUID().toString(),
                            partId = p.id,
                            roundNumber = rIdx + 1,
                            rawInstruction = r.rawInstruction,
                            colorHex = r.colorHex ?: p.colorHex,
                            consumedStitches = r.consumedStitches,
                            producedStitches = r.producedStitches,
                            declaredStitches = r.declaredStitches,
                            isValid = r.isValid,
                            createdAt = now
                        )
                    } ?: emptyList()

                    ProjectPart(
                        id = if (p.id.isNotBlank()) p.id else UUID.randomUUID().toString(),
                        projectId = stateSnapshot.projectId,
                        name = p.name,
                        topologyType = p.topologyType,
                        sortOrder = idx,
                        transformPositionX = sessionTransform?.posX ?: existingPart?.transformPositionX ?: 0f,
                        transformPositionY = sessionTransform?.posY ?: existingPart?.transformPositionY ?: 0f,
                        transformPositionZ = sessionTransform?.posZ ?: existingPart?.transformPositionZ ?: 0f,
                        transformRotationX = sessionTransform?.rotX ?: existingPart?.transformRotationX ?: 0f,
                        transformRotationY = sessionTransform?.rotY ?: existingPart?.transformRotationY ?: 0f,
                        transformRotationZ = sessionTransform?.rotZ ?: existingPart?.transformRotationZ ?: 0f,
                        isValid = p.isValid,
                        createdAt = existingPart?.createdAt ?: now,
                        rounds = rounds
                    )
                }

                val projectToSave = existing?.copy(
                    title = stateSnapshot.projectTitle,
                    hookSizeMm = stateSnapshot.hookSizeMm,
                    updatedAt = now,
                    parts = partsToPersist
                ) ?: Project(
                    id = stateSnapshot.projectId,
                    title = stateSnapshot.projectTitle,
                    hookSizeMm = stateSnapshot.hookSizeMm,
                    yarnWeightCategory = YarnWeightCategory.entries.firstOrNull { it.displayName == stateSnapshot.yarnWeightName } ?: YarnWeightCategory.MEDIUM,
                    isValid = stateSnapshot.validationStatus == LinterValidationStatus.VALID,
                    createdAt = now,
                    updatedAt = now,
                    parts = partsToPersist
                )
                repo.insertOrUpdateProject(projectToSave)
                syncEngine?.markPendingChanges()
            } catch (_: Throwable) {}
        }
    }

    private fun loadProjectFromRepositoryOrSession(projectId: String) {
        viewModelScope.launch {
            val repoProject = withContext(defaultDispatcher) {
                projectRepository?.getProjectById(projectId)
            }
            if (repoProject != null && repoProject.parts.isNotEmpty()) {
                val uiParts = repoProject.parts.map { part ->
                    ProjectPartUiModel(
                        id = part.id,
                        name = part.name,
                        roundCount = part.rounds.size,
                        colorHex = part.rounds.firstOrNull()?.colorHex ?: "#E06D53",
                        isValid = part.isValid,
                        sortOrder = part.sortOrder,
                        topologyType = part.topologyType
                    )
                }
                val roundsMap = repoProject.parts.associate { part ->
                    part.id to part.rounds.map { r ->
                        RoundItemUiModel(
                            id = r.id,
                            roundNumber = r.roundNumber,
                            rawInstruction = r.rawInstruction,
                            producedStitches = r.producedStitches,
                            consumedStitches = r.consumedStitches,
                            declaredStitches = r.declaredStitches,
                            isValid = r.isValid,
                            colorHex = r.colorHex
                        )
                    }
                }
                val firstPartId = uiParts.first().id
                val activeRounds = roundsMap[firstPartId] ?: emptyList()

                _state.update {
                    it.copy(
                        projectId = repoProject.id,
                        projectTitle = repoProject.title,
                        hookSizeMm = repoProject.hookSizeMm,
                        yarnWeightName = repoProject.yarnWeightCategory.displayName,
                        customStitchWidthMm = repoProject.customStitchWidthMm,
                        customStitchHeightMm = repoProject.customStitchHeightMm,
                        parts = uiParts,
                        roundsByPartId = roundsMap,
                        selectedPartId = firstPartId,
                        rounds = activeRounds,
                        selectedRoundId = activeRounds.lastOrNull()?.id,
                        currentPeelRound = activeRounds.size
                    )
                }
                publishCurrentSessionSnapshot()
                recalculateAndRebuildMesh(activeRounds)
            } else if (!applySessionSnapshotIfAvailable(projectId)) {
                _state.update {
                    it.copy(
                        projectId = projectId,
                        projectTitle = "Proyecto ${projectId.take(8)}"
                    )
                }
                publishCurrentSessionSnapshot()
            }
        }
    }

    private fun applySessionSnapshotIfAvailable(targetProjectId: String): Boolean {
        val snapshot = ProjectPartsSessionStore.getSnapshot(targetProjectId) ?: return false
        if (snapshot.parts.isEmpty()) return false
        val currentSelectedId = _state.value.selectedPartId
        val nextSelectedId = if (snapshot.parts.any { it.id == currentSelectedId }) {
            currentSelectedId
        } else {
            snapshot.parts.first().id
        }
        val activeRounds = snapshot.roundsByPartId[nextSelectedId]
            ?: _state.value.rounds
        _state.update {
            it.copy(
                projectId = snapshot.projectId,
                projectTitle = snapshot.projectTitle,
                parts = snapshot.parts,
                roundsByPartId = snapshot.roundsByPartId,
                selectedPartId = nextSelectedId,
                rounds = activeRounds,
                selectedRoundId = activeRounds.lastOrNull()?.id,
                currentPeelRound = activeRounds.size
            )
        }
        recalculateAndRebuildMesh(activeRounds)
        return true
    }

    fun processIntent(intent: WorkspaceIntent) {
        when (intent) {
            is WorkspaceIntent.LoadProject -> {
                loadProjectFromRepositoryOrSession(intent.projectId)
            }

            is WorkspaceIntent.SyncFromSession -> {
                applySessionSnapshotIfAvailable(_state.value.projectId)
                refreshCustomTensionFromRepository(_state.value.projectId)
            }

            is WorkspaceIntent.EditRoundInstruction -> {
                val currentRounds = _state.value.rounds
                val targetIndex = currentRounds.indexOfFirst { it.id == intent.roundId }
                if (targetIndex != -1) {
                    val targetRound = currentRounds[targetIndex]
                    val lexerRes = com.crisanfitos.stitchmesh3d.core.engine.lexer.CrochetLexer.tokenize(intent.newInstruction)
                    val header = lexerRes.roundHeader
                    if (header != null && header.isRange && header.endRound > header.startRound) {
                        // Expansión multi-vuelta (SM-090): V3-V6: 18 pb genera las 4 vueltas correspondientes
                        val body = intent.newInstruction.substring(header.endIndex).trim().ifBlank { intent.newInstruction }
                        val newRoundsList = mutableListOf<RoundItemUiModel>()
                        for (rNum in header.startRound..header.endRound) {
                            newRoundsList.add(
                                RoundItemUiModel(
                                    id = if (rNum == header.startRound) targetRound.id else "r$rNum",
                                    roundNumber = rNum,
                                    rawInstruction = "V$rNum: $body",
                                    colorHex = targetRound.colorHex,
                                    expectedBaseStitches = targetRound.expectedBaseStitches
                                )
                            )
                        }
                        val shiftedRemaining = currentRounds.subList(targetIndex + 1, currentRounds.size).mapIndexed { idx, remainingRound ->
                            val shiftedNumber = header.endRound + 1 + idx
                            remainingRound.copy(
                                roundNumber = shiftedNumber,
                                id = "r$shiftedNumber"
                            )
                        }
                        val updatedRounds = currentRounds.take(targetIndex) + newRoundsList + shiftedRemaining
                        syncPartRoundsAndRebuild(updatedRounds)
                    } else {
                        val updatedRounds = currentRounds.map { round ->
                            if (round.id == intent.roundId) {
                                round.copy(rawInstruction = intent.newInstruction)
                            } else {
                                round
                            }
                        }
                        syncPartRoundsAndRebuild(updatedRounds)
                    }
                }
            }

            is WorkspaceIntent.ChangeRoundColor -> {
                val updatedRounds = _state.value.rounds.map { round ->
                    if (round.id == intent.roundId) {
                        round.copy(colorHex = intent.colorHex)
                    } else {
                        round
                    }
                }
                syncPartRoundsAndRebuild(updatedRounds)
            }

            is WorkspaceIntent.SelectRound -> {
                _state.update { it.copy(selectedRoundId = intent.roundId) }
            }

            is WorkspaceIntent.AddRound -> {
                val currentRounds = _state.value.rounds
                val nextNumber = (currentRounds.maxOfOrNull { it.roundNumber } ?: 0) + 1
                val lastRoundProduced = currentRounds.lastOrNull()?.producedStitches ?: 6
                val newRoundId = "r$nextNumber"
                val newRound = RoundItemUiModel(
                    id = newRoundId,
                    roundNumber = nextNumber,
                    rawInstruction = "$lastRoundProduced pb",
                    producedStitches = lastRoundProduced,
                    consumedStitches = lastRoundProduced,
                    declaredStitches = null,
                    isValid = true,
                    colorHex = currentRounds.lastOrNull()?.colorHex ?: "#E06D53"
                )
                val newRounds = currentRounds + newRound
                _state.update {
                    it.copy(
                        selectedRoundId = newRoundId,
                        newlyCreatedRoundId = newRoundId,
                        currentPeelRound = nextNumber
                    )
                }
                syncPartRoundsAndRebuild(newRounds)
                viewModelScope.launch {
                    _effects.emit(WorkspaceEffect.ScrollToRound(newRoundId))
                }
            }

            is WorkspaceIntent.ConsumeInitialFocus -> {
                _state.update { it.copy(newlyCreatedRoundId = null) }
            }

            is WorkspaceIntent.DeleteRound -> {
                val currentRounds = _state.value.rounds
                if (currentRounds.size > 1) {
                    val filtered = currentRounds.filter { it.id != intent.roundId }
                    val newActiveId = if (_state.value.selectedRoundId == intent.roundId) {
                        filtered.lastOrNull()?.id
                    } else {
                        _state.value.selectedRoundId
                    }
                    _state.update { it.copy(selectedRoundId = newActiveId) }
                    syncPartRoundsAndRebuild(filtered)
                }
            }

            is WorkspaceIntent.ApplySuggestion -> {
                val updatedRounds = _state.value.rounds.map { round ->
                    if (round.id == intent.roundId) {
                        round.copy(rawInstruction = intent.suggestion.correctedText)
                    } else {
                        round
                    }
                }
                syncPartRoundsAndRebuild(updatedRounds)
            }

            is WorkspaceIntent.SelectPart -> {
                val targetPartId = intent.partId
                if (targetPartId == _state.value.selectedPartId) return
                val currentPartId = _state.value.selectedPartId
                val currentMap = _state.value.roundsByPartId.toMutableMap()
                currentMap[currentPartId] = _state.value.rounds
                val targetRounds = currentMap[targetPartId] ?: listOf(
                    RoundItemUiModel(
                        id = "${targetPartId}_r1",
                        roundNumber = 1,
                        rawInstruction = "AM 6",
                        producedStitches = 6,
                        consumedStitches = 0,
                        declaredStitches = null,
                        isValid = true,
                        colorHex = _state.value.parts.find { it.id == targetPartId }?.colorHex ?: "#E06D53"
                    )
                )
                currentMap[targetPartId] = targetRounds

                _state.update {
                    it.copy(
                        selectedPartId = targetPartId,
                        roundsByPartId = currentMap,
                        selectedRoundId = targetRounds.lastOrNull()?.id,
                        currentPeelRound = targetRounds.size
                    )
                }
                publishCurrentSessionSnapshot()
                recalculateAndRebuildMesh(targetRounds)
            }

            is WorkspaceIntent.AddPart -> {
                processIntent(WorkspaceIntent.OpenAddPartDialog)
            }

            is WorkspaceIntent.OpenAddPartDialog -> {
                _state.update { it.copy(showAddPartDialog = true, partActionError = null) }
            }

            is WorkspaceIntent.DismissPartDialogs -> {
                _state.update {
                    it.copy(
                        showAddPartDialog = false,
                        showRenamePartDialog = false,
                        showDeletePartDialog = false,
                        partActionTarget = null,
                        partActionError = null
                    )
                }
            }

            is WorkspaceIntent.CreatePart -> {
                val trimmed = intent.name.trim()
                val currentParts = _state.value.parts
                if (trimmed.isEmpty()) {
                    _state.update { it.copy(partActionError = "El nombre no puede estar vacío") }
                    return
                }
                if (currentParts.any { it.name.equals(trimmed, ignoreCase = true) }) {
                    _state.update { it.copy(partActionError = "Ya existe una pieza con el nombre '$trimmed'") }
                    return
                }
                val nextNum = (currentParts.maxOfOrNull { it.id.removePrefix("p").toIntOrNull() ?: 0 } ?: 0) + 1
                val newPartId = "p$nextNum"
                val initialInstruction = when (intent.topologyType) {
                    PartTopologyType.FLAT_PANEL -> "10 cad"
                    else -> "AM 6"
                }
                val initialProduced = when (intent.topologyType) {
                    PartTopologyType.FLAT_PANEL -> 10
                    else -> 6
                }
                val initialRound = RoundItemUiModel(
                    id = "${newPartId}_r1",
                    roundNumber = 1,
                    rawInstruction = initialInstruction,
                    producedStitches = initialProduced,
                    consumedStitches = 0,
                    declaredStitches = null,
                    isValid = true,
                    colorHex = intent.colorHex
                )
                val newPart = ProjectPartUiModel(
                    id = newPartId,
                    name = trimmed,
                    roundCount = 1,
                    colorHex = intent.colorHex,
                    isValid = true,
                    sortOrder = currentParts.size,
                    topologyType = intent.topologyType
                )
                val currentMap = _state.value.roundsByPartId.toMutableMap()
                currentMap[_state.value.selectedPartId] = _state.value.rounds
                currentMap[newPartId] = listOf(initialRound)

                _state.update {
                    it.copy(
                        parts = currentParts + newPart,
                        selectedPartId = newPartId,
                        roundsByPartId = currentMap,
                        selectedRoundId = initialRound.id,
                        currentPeelRound = 1,
                        showAddPartDialog = false,
                        partActionError = null
                    )
                }
                publishCurrentSessionSnapshot()
                recalculateAndRebuildMesh(listOf(initialRound))
                viewModelScope.launch {
                    _effects.emit(WorkspaceEffect.ShowToast("Pieza '$trimmed' creada"))
                }
            }

            is WorkspaceIntent.OpenRenamePartDialog -> {
                val target = _state.value.parts.find { it.id == intent.partId }
                if (target != null) {
                    _state.update {
                        it.copy(
                            showRenamePartDialog = true,
                            partActionTarget = target,
                            partActionError = null
                        )
                    }
                }
            }

            is WorkspaceIntent.ConfirmRenamePart -> {
                val trimmed = intent.newName.trim()
                val currentParts = _state.value.parts
                if (trimmed.isEmpty()) {
                    _state.update { it.copy(partActionError = "El nombre no puede estar vacío") }
                    return
                }
                if (currentParts.any { it.id != intent.partId && it.name.equals(trimmed, ignoreCase = true) }) {
                    _state.update { it.copy(partActionError = "Ya existe otra pieza con el nombre '$trimmed'") }
                    return
                }
                val updatedParts = currentParts.map {
                    if (it.id == intent.partId) it.copy(name = trimmed) else it
                }
                _state.update {
                    it.copy(
                        parts = updatedParts,
                        showRenamePartDialog = false,
                        partActionTarget = null,
                        partActionError = null
                    )
                }
                publishCurrentSessionSnapshot()
                viewModelScope.launch {
                    _effects.emit(WorkspaceEffect.ShowToast("Pieza renombrada a '$trimmed'"))
                }
            }

            is WorkspaceIntent.DuplicatePart -> {
                val source = _state.value.parts.find { it.id == intent.partId } ?: return
                val currentMap = _state.value.roundsByPartId.toMutableMap()
                currentMap[_state.value.selectedPartId] = _state.value.rounds
                val sourceRounds = currentMap[intent.partId] ?: emptyList()

                var dupName = "${source.name} (Copia)"
                var counter = 2
                while (_state.value.parts.any { it.name.equals(dupName, ignoreCase = true) }) {
                    dupName = "${source.name} (Copia $counter)"
                    counter++
                }

                val nextNum = (_state.value.parts.maxOfOrNull { it.id.removePrefix("p").toIntOrNull() ?: 0 } ?: 0) + 1
                val newPartId = "p$nextNum"
                val clonedRounds = sourceRounds.map { r ->
                    r.copy(id = "${newPartId}_r${r.roundNumber}")
                }
                val duplicatedPart = ProjectPartUiModel(
                    id = newPartId,
                    name = dupName,
                    roundCount = clonedRounds.size,
                    colorHex = source.colorHex,
                    isValid = source.isValid,
                    sortOrder = _state.value.parts.size,
                    topologyType = source.topologyType
                )
                currentMap[newPartId] = clonedRounds

                _state.update {
                    it.copy(
                        parts = it.parts + duplicatedPart,
                        selectedPartId = newPartId,
                        roundsByPartId = currentMap,
                        selectedRoundId = clonedRounds.lastOrNull()?.id,
                        currentPeelRound = clonedRounds.size
                    )
                }
                publishCurrentSessionSnapshot()
                recalculateAndRebuildMesh(clonedRounds)
                viewModelScope.launch {
                    _effects.emit(WorkspaceEffect.ShowToast("Pieza duplicada: '$dupName'"))
                }
            }

            is WorkspaceIntent.OpenDeletePartDialog -> {
                val target = _state.value.parts.find { it.id == intent.partId }
                if (target != null) {
                    if (_state.value.parts.size <= 1) {
                        viewModelScope.launch {
                            _effects.emit(WorkspaceEffect.ShowToast("No se puede eliminar la única pieza del proyecto"))
                        }
                    } else {
                        _state.update {
                            it.copy(
                                showDeletePartDialog = true,
                                partActionTarget = target
                            )
                        }
                    }
                }
            }

            is WorkspaceIntent.ConfirmDeletePart -> {
                val currentParts = _state.value.parts
                if (currentParts.size <= 1) {
                    viewModelScope.launch {
                        _effects.emit(WorkspaceEffect.ShowToast("No se puede eliminar la única pieza del proyecto"))
                    }
                    _state.update { it.copy(showDeletePartDialog = false, partActionTarget = null) }
                    return
                }
                val remainingParts = currentParts.filter { it.id != intent.partId }
                val currentMap = _state.value.roundsByPartId.toMutableMap()
                currentMap.remove(intent.partId)

                val newSelectedId = if (_state.value.selectedPartId == intent.partId) {
                    remainingParts.first().id
                } else {
                    _state.value.selectedPartId
                }
                val newRounds = currentMap[newSelectedId] ?: emptyList()

                _state.update {
                    it.copy(
                        parts = remainingParts,
                        selectedPartId = newSelectedId,
                        roundsByPartId = currentMap,
                        selectedRoundId = newRounds.lastOrNull()?.id,
                        currentPeelRound = newRounds.size,
                        showDeletePartDialog = false,
                        partActionTarget = null
                    )
                }
                publishCurrentSessionSnapshot()
                recalculateAndRebuildMesh(newRounds)
                viewModelScope.launch {
                    _effects.emit(WorkspaceEffect.ShowToast("Pieza eliminada"))
                }
            }

            is WorkspaceIntent.ReorderPart -> {
                val currentParts = _state.value.parts.toMutableList()
                val index = currentParts.indexOfFirst { it.id == intent.partId }
                if (index != -1 && intent.toIndex in currentParts.indices && index != intent.toIndex) {
                    val item = currentParts.removeAt(index)
                    currentParts.add(intent.toIndex, item)
                    val reindexed = currentParts.mapIndexed { idx, p -> p.copy(sortOrder = idx) }
                    _state.update { it.copy(parts = reindexed) }
                    publishCurrentSessionSnapshot()
                }
            }

            is WorkspaceIntent.SelectPeelRound -> {
                _state.update { it.copy(currentPeelRound = intent.roundNumber) }
                // Reconstruir malla con el límite del peel slider
                recalculateAndRebuildMesh(_state.value.rounds, peelLimit = intent.roundNumber)
            }

            is WorkspaceIntent.ToggleWireframe -> {
                _state.update { it.copy(isWireframe = intent.isWireframe) }
            }

            is WorkspaceIntent.ToggleStuffingSimulation -> {
                _state.update { it.copy(isStuffingSimulationEnabled = intent.enabled) }
                recalculateAndRebuildMesh(_state.value.rounds)
            }

            is WorkspaceIntent.ToggleVolumetricYarn -> {
                _state.update { it.copy(isVolumetricYarnEnabled = intent.enabled) }
                recalculateAndRebuildMesh(_state.value.rounds)
            }

            is WorkspaceIntent.ToggleFullscreen -> {
                _state.update { it.copy(isFullscreenViewport = intent.isFullscreen) }
            }

            is WorkspaceIntent.ToggleKeyboard -> {
                _state.update { it.copy(showQuickKeyboard = intent.show) }
            }

            is WorkspaceIntent.InsertTokenAtActiveRound -> {
                val activeId = _state.value.selectedRoundId
                val target = _state.value.rounds.firstOrNull { it.id == activeId }
                    ?: _state.value.rounds.lastOrNull()
                if (target != null) {
                    val updatedText = CrochetTokenFormatter.insertToken(target.rawInstruction, intent.token)
                    processIntent(WorkspaceIntent.EditRoundInstruction(target.id, updatedText))
                }
            }

            is WorkspaceIntent.DeleteCharFromActiveRound -> {
                val activeId = _state.value.selectedRoundId
                val target = _state.value.rounds.firstOrNull { it.id == activeId }
                    ?: _state.value.rounds.lastOrNull()
                if (target != null) {
                    val updatedText = CrochetTokenFormatter.deleteLastChar(target.rawInstruction)
                    processIntent(WorkspaceIntent.EditRoundInstruction(target.id, updatedText))
                }
            }
        }
    }

    private fun syncPartRoundsAndRebuild(
        updatedRounds: List<RoundItemUiModel>,
        peelLimit: Int? = null
    ) {
        val currentPartId = _state.value.selectedPartId
        val updatedMap = _state.value.roundsByPartId.toMutableMap()
        updatedMap[currentPartId] = updatedRounds
        val updatedParts = _state.value.parts.map {
            if (it.id == currentPartId) it.copy(roundCount = updatedRounds.size) else it
        }
        _state.update {
            val next = it.copy(
                parts = updatedParts,
                roundsByPartId = updatedMap,
                rounds = updatedRounds
            )
            publishCurrentSessionSnapshot(next)
            next
        }
        recalculateAndRebuildMesh(updatedRounds, peelLimit)
    }

    private fun refreshCustomTensionFromRepository(projectId: String) {
        val repo = projectRepository ?: return
        if (projectId.isBlank()) return
        viewModelScope.launch {
            val project = withContext(defaultDispatcher) {
                runCatching { repo.getProjectById(projectId) }.getOrNull()
            } ?: return@launch

            val current = _state.value
            if (current.customStitchWidthMm != project.customStitchWidthMm ||
                current.customStitchHeightMm != project.customStitchHeightMm
            ) {
                _state.update {
                    it.copy(
                        customStitchWidthMm = project.customStitchWidthMm,
                        customStitchHeightMm = project.customStitchHeightMm
                    )
                }
                recalculateAndRebuildMesh(_state.value.rounds)
            }
        }
    }

    private fun recalculateAndRebuildMesh(
        updatedRounds: List<RoundItemUiModel>,
        peelLimit: Int? = null
    ) {
        viewModelScope.launch {
            val (validatedRounds, hasErrors, errorCount) = withContext(defaultDispatcher) {
                var prevStitches = 0
                var errorCounter = 0
                val currentTopology = _state.value.parts.find { it.id == _state.value.selectedPartId }?.topologyType
                    ?: PartTopologyType.CLOSED_FILLED
                val validated = updatedRounds.mapIndexed { index, round ->
                    val expectedBase = if (index == 0) 0 else prevStitches
                    val result = ArithmeticValidator.validateRound(
                        rawLine = round.rawInstruction,
                        previousRoundStitches = expectedBase,
                        topologyType = currentTopology
                    )
                    if (!result.isValid) {
                        errorCounter++
                    }
                    val newRound = round.copy(
                        producedStitches = result.totalProduced,
                        consumedStitches = result.totalConsumed,
                        declaredStitches = result.declaredCount,
                        isValid = result.isValid,
                        errorMessage = if (result.isValid) null else result.message,
                        expectedBaseStitches = expectedBase
                    )
                    if (result.isValid) {
                        prevStitches = result.totalProduced
                    }
                    newRound
                }
                Triple(validated, errorCounter > 0, errorCounter)
            }

            val status = if (hasErrors) LinterValidationStatus.HAS_ERRORS else LinterValidationStatus.VALID

            // Generar o congelar geometría 3D
            val hookMm = _state.value.hookSizeMm
            val yarnName = _state.value.yarnWeightName
            val effectiveLimit = peelLimit ?: _state.value.currentPeelRound

            val validRounds = validatedRounds.filter { it.isValid }
            val effectiveRounds = if (effectiveLimit in 1..validRounds.size) {
                validRounds.take(effectiveLimit)
            } else {
                validRounds
            }

            var newMesh = _state.value.meshGeometry
            var lastValid = _state.value.lastValidMesh

            if (!hasErrors && effectiveRounds.isNotEmpty()) {
                val meshResult = withContext(defaultDispatcher) {
                    try {
                        val stitchWidthMm = _state.value.customStitchWidthMm?.takeIf { it > 0f } ?: (hookMm * 1.1f)
                        val stitchHeightMm = _state.value.customStitchHeightMm?.takeIf { it > 0f } ?: (hookMm * 1.25f)
                        val stitchThicknessMm = stitchWidthMm * 0.5f
                        val gauge = YarnGaugeStandard(
                            id = 1,
                            yarnWeightCategory = YarnWeightCategory.MEDIUM,
                            categoryName = yarnName,
                            hookSizeMm = hookMm,
                            stitchWidthMm = stitchWidthMm,
                            stitchHeightMm = stitchHeightMm,
                            stitchThicknessMm = stitchThicknessMm
                        )
                        val currentTopology = _state.value.parts.find { it.id == _state.value.selectedPartId }?.topologyType
                            ?: PartTopologyType.CLOSED_FILLED
                        val partColor = _state.value.parts.find { it.id == _state.value.selectedPartId }?.colorHex ?: "#E06D53"

                        if (currentTopology == PartTopologyType.FLAT_PANEL) {
                            val allRoundInstances = ArrayList<List<com.crisanfitos.stitchmesh3d.core.engine.parser.StitchInstance>>()
                            for (r in effectiveRounds) {
                                val parsed = CrochetParser.parse(r.rawInstruction)
                                val instances = parsed.ast?.flatten()?.flatMap { inst ->
                                    if (inst.stitchType is StitchType.MagicRing) {
                                        val count = (inst.stitchType as StitchType.MagicRing).stitchCount
                                        List(count) {
                                            com.crisanfitos.stitchmesh3d.core.engine.parser.StitchInstance(
                                                stitchType = StitchType.SingleCrochet,
                                                indexInRound = 0,
                                                colorHex = inst.colorHex ?: r.colorHex ?: partColor
                                            )
                                        }
                                    } else {
                                        listOf(inst.copy(colorHex = inst.colorHex ?: r.colorHex ?: partColor))
                                    }
                                } ?: emptyList()
                                if (instances.isNotEmpty()) {
                                    val repeatCount = if (parsed.ast?.header?.isRange == true) {
                                        (parsed.ast.header.endRound - parsed.ast.header.startRound + 1).coerceAtLeast(1)
                                    } else 1
                                    repeat(repeatCount) {
                                        allRoundInstances.add(instances)
                                    }
                                }
                            }
                            if (allRoundInstances.isNotEmpty()) {
                                val volumetricMesh = if (_state.value.isVolumetricYarnEnabled) {
                                    val frames = ProceduralYarnLoopInstancer.extractFramesFromPlanarRows(
                                        rows = allRoundInstances,
                                        gauge = gauge,
                                        peelLimit = effectiveLimit,
                                        defaultColorHex = partColor
                                    )
                                    ProceduralYarnLoopInstancer.buildVolumetricMesh(frames)
                                } else null

                                volumetricMesh ?: PlanarMeshGenerator.generatePlanarMesh(
                                    rounds = allRoundInstances,
                                    gauge = gauge,
                                    defaultColorHex = partColor
                                )
                            } else null
                        } else {
                            val ringProfiles = ArrayList<RingProfile>()
                            var prevRing: RingProfile? = null
                            for ((idx, r) in effectiveRounds.withIndex()) {
                                val parsed = CrochetParser.parse(r.rawInstruction)
                                val instances = parsed.ast?.flatten()?.flatMap { inst ->
                                    if (inst.stitchType is StitchType.MagicRing) {
                                        val count = (inst.stitchType as StitchType.MagicRing).stitchCount
                                        List(count) {
                                            com.crisanfitos.stitchmesh3d.core.engine.parser.StitchInstance(
                                                stitchType = StitchType.SingleCrochet,
                                                indexInRound = 0,
                                                colorHex = inst.colorHex ?: r.colorHex ?: partColor
                                            )
                                        }
                                    } else {
                                        listOf(inst.copy(colorHex = inst.colorHex ?: r.colorHex ?: partColor))
                                    }
                                } ?: emptyList()

                                if (instances.isNotEmpty()) {
                                    val repeatCount = if (parsed.ast?.header?.isRange == true) {
                                        (parsed.ast.header.endRound - parsed.ast.header.startRound + 1).coerceAtLeast(1)
                                    } else 1
                                    repeat(repeatCount) {
                                        val ring = RingProfileGenerator.generateRingFromInstances(
                                            roundIndex = ringProfiles.size + 1,
                                            instances = instances,
                                            gaugeStandard = gauge,
                                            previousRing = prevRing,
                                            isContinuousSpiral = true
                                        )
                                        ringProfiles.add(ring)
                                        prevRing = ring
                                    }
                                }
                            }
                            if (ringProfiles.isNotEmpty()) {
                                val includePolarCap = (currentTopology == PartTopologyType.CLOSED_FILLED)
                                val wallThicknessMm = if (currentTopology == PartTopologyType.SEMI_CLOSED_TUBE) {
                                    gauge.stitchThicknessMm.toFloat()
                                } else {
                                    0f
                                }
                                val volumetricMesh = if (_state.value.isVolumetricYarnEnabled) {
                                    val frames = ProceduralYarnLoopInstancer.extractFramesFromRings(
                                        rings = ringProfiles,
                                        gauge = gauge,
                                        peelLimit = effectiveLimit,
                                        defaultColorHex = partColor
                                    )
                                    ProceduralYarnLoopInstancer.buildVolumetricMesh(frames)
                                } else null

                                val rawMesh = volumetricMesh ?: AdaptiveTessellator.tessellate(
                                    rings = ringProfiles,
                                    includePolarCap = includePolarCap,
                                    defaultColorHex = partColor,
                                    wallThicknessMm = wallThicknessMm,
                                    decoupledStitchQuads = true
                                )
                                if (_state.value.isStuffingSimulationEnabled && volumetricMesh == null) {
                                    StuffingInflationFilter.applyInflation(rawMesh, currentTopology)
                                } else {
                                    rawMesh
                                }
                            } else null
                        }
                    } catch (_: Throwable) {
                        null
                    }
                }

                if (meshResult != null) {
                    newMesh = meshResult
                    lastValid = meshResult
                }
            } else if (hasErrors) {
                // Congelamiento de malla previa sin crashear el renderizado 3D (SM-029)
                newMesh = lastValid
            }

            _state.update { current ->
                val currentPartId = current.selectedPartId
                val updatedMap = current.roundsByPartId.toMutableMap()
                updatedMap[currentPartId] = validatedRounds
                val updatedParts = current.parts.map { p ->
                    if (p.id == currentPartId) p.copy(roundCount = validatedRounds.size, isValid = !hasErrors) else p
                }
                val nextState = current.copy(
                    parts = updatedParts,
                    roundsByPartId = updatedMap,
                    rounds = validatedRounds,
                    validationStatus = status,
                    inconsistencyCount = errorCount,
                    isMeshFrozenDueToError = hasErrors && lastValid != null,
                    meshGeometry = newMesh,
                    lastValidMesh = lastValid
                )
                publishCurrentSessionSnapshot(nextState)
                nextState
            }
        }
    }
}
