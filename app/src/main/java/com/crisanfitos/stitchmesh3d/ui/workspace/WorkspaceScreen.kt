package com.crisanfitos.stitchmesh3d.ui.workspace

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.crisanfitos.stitchmesh3d.ui.dashboard.components.LinterValidationStatus
import com.crisanfitos.stitchmesh3d.core.export.ExportableMeshPart
import com.crisanfitos.stitchmesh3d.domain.model.PatternRound
import com.crisanfitos.stitchmesh3d.domain.model.Project
import com.crisanfitos.stitchmesh3d.domain.model.ProjectPart
import com.crisanfitos.stitchmesh3d.ui.workspace.dialogs.AddPartDialog
import com.crisanfitos.stitchmesh3d.ui.workspace.dialogs.DeletePartConfirmDialog
import com.crisanfitos.stitchmesh3d.ui.workspace.dialogs.ExportTechnicalDialog
import com.crisanfitos.stitchmesh3d.ui.workspace.dialogs.RenamePartDialog

/**
 * Pantalla principal del Workspace CAD de StitchMesh 3D conectada a [WorkspaceViewModel].
 * Conforme a Documentación/implementation_plan.md (§1, §2 Fase 3),
 * design_brief_responsive_tablet_ux.md (§2) y SM-029 / SM-031.
 *
 * Expone la interfaz de usuario adaptativa para edición y renderizado 3D:
 * - En tablets horizontales (>= 840dp): Dual-Pane simultáneo (40% editor / 60% viewport 3D).
 * - En móviles y ventanas compactas (< 840dp): Pestañas "Editor" vs "Visor 3D" con FAB.
 * - Gestión completa de partes compuestas (CRUD de piezas en proyecto) (RF-4.1).
 */
@Composable
fun WorkspaceScreen(
    projectId: String? = null,
    onBackToDashboard: () -> Unit,
    modifier: Modifier = Modifier,
    onCalibrateTension: (() -> Unit)? = null,
    onNavigateToAssembly: (() -> Unit)? = null,
    viewModel: WorkspaceViewModel = viewModel()
) {
    LaunchedEffect(projectId) {
        if (projectId != null) {
            viewModel.processIntent(WorkspaceIntent.LoadProject(projectId))
        } else {
            viewModel.processIntent(WorkspaceIntent.SyncFromSession)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.processIntent(WorkspaceIntent.SyncFromSession)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val state by viewModel.state.collectAsState()
    var showExportDialog by remember { mutableStateOf(false) }

    AdaptiveWorkspaceScaffold(
        projectTitle = state.projectTitle,
        hookSizeMm = state.hookSizeMm,
        yarnWeightName = state.yarnWeightName,
        parts = state.parts,
        selectedPartId = state.selectedPartId,
        rounds = state.rounds,
        validationStatus = state.validationStatus,
        selectedRoundId = state.selectedRoundId,
        showQuickKeyboard = state.showQuickKeyboard,
        onBackClick = onBackToDashboard,
        onCalibrateTensionClick = onCalibrateTension,
        onAssemblyClick = onNavigateToAssembly,
        onExportClick = { showExportDialog = true },
        syncStatus = state.syncStatus,
        onPartSelected = { viewModel.processIntent(WorkspaceIntent.SelectPart(it)) },
        onRoundSelected = { viewModel.processIntent(WorkspaceIntent.SelectRound(it)) },
        onRoundColorChanged = { id, hex -> viewModel.processIntent(WorkspaceIntent.ChangeRoundColor(id, hex)) },
        onInstructionChanged = { id, text -> viewModel.processIntent(WorkspaceIntent.EditRoundInstruction(id, text)) },
        onAddRound = { viewModel.processIntent(WorkspaceIntent.AddRound) },
        onDeleteRound = { viewModel.processIntent(WorkspaceIntent.DeleteRound(it)) },
        onAddPart = { viewModel.processIntent(WorkspaceIntent.OpenAddPartDialog) },
        onRenamePart = { viewModel.processIntent(WorkspaceIntent.OpenRenamePartDialog(it)) },
        onDuplicatePart = { viewModel.processIntent(WorkspaceIntent.DuplicatePart(it)) },
        onDeletePart = { viewModel.processIntent(WorkspaceIntent.OpenDeletePartDialog(it)) },
        onApplySuggestion = { id, sug -> viewModel.processIntent(WorkspaceIntent.ApplySuggestion(id, sug)) },
        newlyCreatedRoundId = state.newlyCreatedRoundId,
        onConsumeFocus = { viewModel.processIntent(WorkspaceIntent.ConsumeInitialFocus) },
        meshGeometry = state.meshGeometry,
        onPeelRoundChanged = { round -> viewModel.processIntent(WorkspaceIntent.SelectPeelRound(round)) },
        modifier = modifier
    )

    if (state.showAddPartDialog) {
        AddPartDialog(
            existingNames = state.parts.map { it.name },
            onDismiss = { viewModel.processIntent(WorkspaceIntent.DismissPartDialogs) },
            onConfirm = { name, colorHex, topologyType ->
                viewModel.processIntent(WorkspaceIntent.CreatePart(name, colorHex, topologyType))
            }
        )
    }

    if (state.showRenamePartDialog && state.partActionTarget != null) {
        RenamePartDialog(
            currentName = state.partActionTarget!!.name,
            existingNames = state.parts.map { it.name },
            onDismiss = { viewModel.processIntent(WorkspaceIntent.DismissPartDialogs) },
            onConfirm = { newName ->
                viewModel.processIntent(WorkspaceIntent.ConfirmRenamePart(state.partActionTarget!!.id, newName))
            }
        )
    }

    if (state.showDeletePartDialog && state.partActionTarget != null) {
        DeletePartConfirmDialog(
            partName = state.partActionTarget!!.name,
            onDismiss = { viewModel.processIntent(WorkspaceIntent.DismissPartDialogs) },
            onConfirm = {
                viewModel.processIntent(WorkspaceIntent.ConfirmDeletePart(state.partActionTarget!!.id))
            }
        )
    }

    if (showExportDialog) {
        val domainParts = state.parts.map { partUi ->
            val roundUis = state.roundsByPartId[partUi.id] ?: emptyList()
            val rounds = roundUis.map { r ->
                PatternRound(
                    id = r.id,
                    partId = partUi.id,
                    roundNumber = r.roundNumber,
                    rawInstruction = r.rawInstruction,
                    colorHex = r.colorHex ?: "#E06D53",
                    consumedStitches = r.consumedStitches,
                    producedStitches = r.producedStitches,
                    declaredStitches = r.declaredStitches,
                    isValid = r.isValid
                )
            }
            ProjectPart(
                id = partUi.id,
                projectId = state.projectId,
                name = partUi.name,
                sortOrder = partUi.sortOrder,
                isValid = rounds.all { it.isValid },
                rounds = rounds
            )
        }
        val currentProject = remember(state) {
            Project(
                id = state.projectId,
                title = state.projectTitle,
                hookSizeMm = state.hookSizeMm,
                customStitchWidthMm = state.customStitchWidthMm,
                customStitchHeightMm = state.customStitchHeightMm,
                isValid = state.validationStatus == LinterValidationStatus.VALID,
                parts = domainParts
            )
        }
        val meshParts = remember(state.parts, state.selectedPartId, state.meshGeometry, state.projectId) {
            val snapshotTransforms = ProjectPartsSessionStore
                .getSnapshot(state.projectId)
                ?.transformsByPartId
                .orEmpty()
            state.parts.mapIndexed { idx, p ->
                val t = snapshotTransforms[p.id]
                val useActiveGeom = p.id == state.selectedPartId &&
                    state.meshGeometry != null &&
                    state.meshGeometry!!.vertexPositions.isNotEmpty()
                val geom = if (useActiveGeom) {
                    state.meshGeometry!!
                } else {
                    com.crisanfitos.stitchmesh3d.ui.assembly.components.AssemblyMeshCombiner.createDefaultPartMesh(
                        com.crisanfitos.stitchmesh3d.ui.assembly.components.SceneGraphItem(
                            id = p.id,
                            name = p.name,
                            colorHex = p.colorHex,
                            roundCount = p.roundCount,
                            topologyType = p.topologyType
                        )
                    )
                }
                ExportableMeshPart(
                    partId = p.id,
                    name = p.name,
                    colorHex = p.colorHex,
                    positions = geom.vertexPositions,
                    normals = geom.vertexNormals,
                    uvs = geom.vertexUvs,
                    indices = geom.indices,
                    translateXMm = t?.posX ?: (idx * 35f),
                    translateYMm = t?.posY ?: 0f,
                    translateZMm = t?.posZ ?: 0f,
                    rotateXDeg = t?.rotX ?: 0f,
                    rotateYDeg = t?.rotY ?: 0f,
                    rotateZDeg = t?.rotZ ?: 0f,
                    isMirrored = t?.isMirrored ?: false
                )
            }
        }

        ExportTechnicalDialog(
            projectTitle = state.projectTitle,
            project = currentProject,
            meshParts = meshParts,
            onDismiss = { showExportDialog = false }
        )
    }
}
