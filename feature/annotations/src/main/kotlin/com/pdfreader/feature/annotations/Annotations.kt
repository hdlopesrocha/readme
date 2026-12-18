package com.pdfreader.feature.annotations

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.outlined.Comment
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.pdfreader.core.common.model.Annotation
import com.pdfreader.core.common.model.AnnotationType
import com.pdfreader.core.common.model.Document
import com.pdfreader.core.common.model.HighlightColor
import com.pdfreader.core.common.model.PageRect
import com.pdfreader.core.common.repository.AnnotationRepository
import com.pdfreader.core.common.repository.DocumentRepository
import com.pdfreader.core.designsystem.EmptyState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.max
import kotlin.math.min

/**
 * Coordinate helpers for annotations. Stored coordinates are normalised to the displayed
 * page (x / pageWidth, y / pageHeight) so they survive zoom, density and orientation
 * changes; these helpers convert between normalised and page-pixel spaces.
 */
object AnnotationGeometry {
    data class PageBoxPx(val left: Float, val top: Float, val right: Float, val bottom: Float)

    fun normalize(leftPx: Float, topPx: Float, rightPx: Float, bottomPx: Float, pageWidth: Float, pageHeight: Float): PageRect {
        if (pageWidth <= 0f || pageHeight <= 0f) return PageRect.EMPTY
        val l = min(leftPx, rightPx) / pageWidth
        val r = max(leftPx, rightPx) / pageWidth
        val t = min(topPx, bottomPx) / pageHeight
        val b = max(topPx, bottomPx) / pageHeight
        return PageRect(l, t, r, b).clamp01()
    }

    fun dragRect(startX: Float, startY: Float, endX: Float, endY: Float, pageWidth: Float, pageHeight: Float): PageRect =
        normalize(startX, startY, endX, endY, pageWidth, pageHeight)

    fun toPagePixels(rect: PageRect, pageWidth: Float, pageHeight: Float): PageBoxPx =
        PageBoxPx(rect.left * pageWidth, rect.top * pageHeight, rect.right * pageWidth, rect.bottom * pageHeight)

    fun radiusPx(sizePx: Float, zoom: Float): Float = sizePx * zoom
}

data class AnnotationWithDocument(val annotation: Annotation, val document: Document?)

data class AllAnnotationsUiState(
    val items: List<AnnotationWithDocument> = emptyList(),
    val loading: Boolean = true,
)

@HiltViewModel
class AllAnnotationsViewModel @Inject constructor(
    private val annotationRepository: AnnotationRepository,
    private val documentRepository: DocumentRepository,
) : ViewModel() {

    val state: StateFlow<AllAnnotationsUiState> = combine(
        annotationRepository.observeAll(),
        documentRepository.observeAllDocuments(),
    ) { annotations, documents ->
        val docs = documents.associateBy { it.id }
        AllAnnotationsUiState(
            items = annotations
                .sortedWith(compareBy({ docs[it.documentId]?.displayName ?: "" }, { it.pageIndex }, { it.createdAt }))
                .map { AnnotationWithDocument(it, docs[it.documentId]) },
            loading = false,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AllAnnotationsUiState())

    fun delete(id: String) {
        viewModelScope.launch { runCatching { annotationRepository.delete(id) } }
    }
}

@Composable
fun AllAnnotationsRoute(
    onBack: () -> Unit,
    onOpenDocument: (documentId: String, pageIndex: Int) -> Unit,
    viewModel: AllAnnotationsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    AllAnnotationsScreen(state = state, onBack = onBack, onOpenDocument = onOpenDocument, onDelete = viewModel::delete)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AllAnnotationsScreen(
    state: AllAnnotationsUiState,
    onBack: () -> Unit,
    onOpenDocument: (documentId: String, pageIndex: Int) -> Unit,
    onDelete: (String) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("All annotations", fontWeight = FontWeight.SemiBold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (state.items.isEmpty() && !state.loading) {
                EmptyState(
                    icon = Icons.Outlined.Comment,
                    title = "No annotations yet",
                    message = "Highlights and notes you add in the viewer are stored locally on this device and listed here. Original PDF files are never modified.",
                )
            } else {
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(state.items, key = { it.annotation.id }) { item ->
                        val ann = item.annotation
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenDocument(ann.documentId, ann.pageIndex) }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (ann.type == AnnotationType.HIGHLIGHT) {
                                Box(
                                    Modifier
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .background(colorOf(ann.color)),
                                )
                            } else {
                                Icon(Icons.Outlined.Comment, contentDescription = "Note", tint = MaterialTheme.colorScheme.tertiary)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    item.document?.title ?: item.document?.displayName ?: "Document",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    (if (ann.type == AnnotationType.HIGHLIGHT) "${ann.color?.label ?: "Yellow"} highlight" else "Note") + " · page ${ann.pageIndex + 1}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                val text = ann.note ?: ann.text
                                if (!text.isNullOrBlank()) {
                                    Spacer(Modifier.height(2.dp))
                                    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            IconButton(onClick = { onDelete(ann.id) }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Delete annotation")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun colorOf(color: HighlightColor?): Color = when (color ?: HighlightColor.YELLOW) {
    HighlightColor.YELLOW -> Color(0xFFFFD54F)
    HighlightColor.GREEN -> Color(0xFF66BB6A)
    HighlightColor.BLUE -> Color(0xFF42A5F5)
    HighlightColor.RED -> Color(0xFFEF5350)
}
