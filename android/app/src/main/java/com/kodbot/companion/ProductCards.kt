package com.kodbot.companion

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.ConcurrentHashMap

/** Product cards are a rendering contract, not a checkout: the action opens
 * the merchant's page and never claims that KodBot collected a payment. */
data class ProductCardItem(
    val title: String,
    val url: String,
    val image: String? = null,
    val price: String? = null,
    val store: String? = null,
    val rating: Double? = null,
    val reviews: Int? = null,
    val note: String? = null,
)

/** The cached reader view of a merchant listing, fetched through the paired
 * computer so the phone never talks to the shop directly. */
data class ListingPreviewRecord(
    val id: String,
    val url: String,
    val title: String,
    val description: String?,
    val price: String?,
    val store: String?,
    val image: String?,
    val fetchedAt: Long,
    val cached: Boolean,
)

data class ProductCardsBlock(val text: String, val items: List<ProductCardItem>)

private val PRODUCT_FENCE = Regex("```(?:products|shopping)\\s*\\r?\\n([\\s\\S]*?)```", RegexOption.IGNORE_CASE)
private const val MAX_PRODUCTS = 12
private val PREVIEW_LIMIT = Semaphore(3)

private fun clean(value: String?, max: Int): String? {
    val text = value?.trim()?.replace(Regex("\\s+"), " ") ?: return null
    return text.take(max).takeIf(String::isNotBlank)
}

private fun webUrl(value: String?): String? {
    val raw = clean(value, 2_000) ?: return null
    return runCatching {
        val uri = URI(raw)
        if ((uri.scheme == "https" || uri.scheme == "http") && !uri.host.isNullOrBlank()) uri.toString() else null
    }.getOrNull()
}

/** Card images load without a tap, so they must not point at the phone's own
 * network or arrive over plain HTTP. */
internal fun safeImageUrl(value: String?): String? {
    val raw = clean(value, 2_000) ?: return null
    val uri = runCatching { URI(raw) }.getOrNull() ?: return null
    if (uri.scheme?.lowercase() != "https" || uri.userInfo != null || uri.host.isNullOrBlank()) return null
    val host = uri.host.lowercase().removeSurrounding("[", "]")
    if (host == "localhost" || host.endsWith(".local") || host.endsWith(".internal")) return null
    if (Regex("^(127\\.|10\\.|192\\.168\\.|169\\.254\\.|172\\.(1[6-9]|2\\d|3[01])\\.)").containsMatchIn(host)) return null
    if (host.contains(":") && (host == "::1" || host.startsWith("fc") || host.startsWith("fd") || host.startsWith("fe8"))) return null
    return uri.toString()
}

private fun textField(entry: JSONObject, name: String): String? =
    if (entry.has(name) && !entry.isNull(name)) entry.optString(name) else null

fun parseProductCards(raw: String): List<ProductCardItem>? {
    val array = runCatching { JSONArray(raw) }.getOrNull() ?: return null
    val items = mutableListOf<ProductCardItem>()
    for (index in 0 until array.length()) {
        val entry = array.optJSONObject(index) ?: continue
        val title = clean(textField(entry, "title"), 180) ?: continue
        val url = webUrl(textField(entry, "url")) ?: continue
        val rating = if (entry.has("rating") && !entry.isNull("rating")) {
            entry.optDouble("rating").takeIf(Double::isFinite)?.coerceIn(0.0, 5.0)
        } else null
        val reviews = if (entry.has("reviews") && !entry.isNull("reviews")) {
            entry.optInt("reviews", -1).takeIf { it >= 0 }?.coerceAtMost(100_000_000)
        } else null
        items += ProductCardItem(
            title = title,
            url = url,
            image = safeImageUrl(textField(entry, "image")),
            price = clean(textField(entry, "price"), 40),
            store = clean(textField(entry, "store"), 80),
            rating = rating,
            reviews = reviews,
            note = clean(textField(entry, "note"), 240),
        )
        if (items.size == MAX_PRODUCTS) break
    }
    return items.takeIf { it.isNotEmpty() }
}

/** Parse the harness's cached listing response. A missing title or id means
 * there is no reader to show, so the card keeps its own text. */
fun parseListingPreview(root: JSONObject): ListingPreviewRecord? {
    val id = clean(root.optString("id"), 64) ?: return null
    val title = clean(root.optString("title"), 300) ?: return null
    val image = root.optString("image").takeIf { it.startsWith("/api/listings/") }
    return ListingPreviewRecord(
        id = id,
        url = root.optString("url"),
        title = title,
        description = clean(root.optString("description"), 1_200),
        price = clean(root.optString("price"), 40),
        store = clean(root.optString("store"), 120),
        image = image,
        fetchedAt = root.optLong("fetchedAt", 0L),
        cached = root.optBoolean("cached", false),
    )
}

/** Split a bot reply into its prose and the product lists it carries. An
 * invalid block stays in the prose instead of being swallowed. */
fun extractProductCards(text: String): ProductCardsBlock {
    val items = mutableListOf<ProductCardItem>()
    var remaining = text
    for (match in PRODUCT_FENCE.findAll(text)) {
        val parsed = parseProductCards(match.groupValues[1]) ?: continue
        items += parsed
        remaining = remaining.replace(match.value, "")
    }
    val unique = items.distinctBy { "${it.url}\u0000${it.title}" }
    return ProductCardsBlock(remaining.trim(), unique.take(MAX_PRODUCTS))
}

private object ListingPreviewCache {
    private val entries = ConcurrentHashMap<String, ListingPreviewRecord>()

    fun get(url: String): ListingPreviewRecord? = entries[url]

    suspend fun load(api: CompanionApi, url: String): ListingPreviewRecord =
        get(url) ?: PREVIEW_LIMIT.withPermit {
            get(url) ?: api.listingPreview(url).also { entries[url] = it }
        }
}

private fun serverImageUrl(connection: CompanionConnection, path: String?): String? {
    if (path.isNullOrBlank() || !path.startsWith("/api/listings/")) return null
    return connection.baseUrl.trimEnd('/') + path
}

private fun isPairedHost(connection: CompanionConnection, url: String): Boolean =
    url.startsWith(connection.baseUrl.trimEnd('/') + "/")

@Composable
private fun productImageRequest(url: String, connection: CompanionConnection): ImageRequest {
    val context = LocalContext.current
    return remember(url, connection.baseUrl, connection.token) {
        ImageRequest.Builder(context)
            .data(url)
            .apply {
                if (isPairedHost(connection, url)) {
                    addHeader("Authorization", "Bearer ${connection.token}")
                }
            }
            .crossfade(true)
            .build()
    }
}

@Composable
fun ProductCards(
    items: List<ProductCardItem>,
    connection: CompanionConnection,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val api = remember(connection) { CompanionApi(connection) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (item in items) {
            ProductCard(item, api, connection)
        }
    }
}

@Composable
private fun ProductCard(item: ProductCardItem, api: CompanionApi, connection: CompanionConnection) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var preview by remember(item.url) { mutableStateOf(ListingPreviewCache.get(item.url)) }
    var loading by remember(item.url) { mutableStateOf(false) }
    var error by remember(item.url) { mutableStateOf(false) }
    var detailsOpen by remember(item.url) { mutableStateOf(false) }
    var lightbox by remember(item.url) { mutableStateOf<String?>(null) }
    var failedPrimary by remember(item.url) { mutableStateOf(false) }
    var failedPreview by remember(item.url) { mutableStateOf(false) }
    var imageLoading by remember(item.url) { mutableStateOf(false) }

    fun load() {
        if (loading) return
        loading = true
        error = false
        scope.launch {
            try {
                preview = ListingPreviewCache.load(api, item.url)
            } catch (failure: Throwable) {
                error = true
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(item.url) {
        if (item.image == null && preview == null) load()
    }

    val primary = item.image?.takeUnless { failedPrimary }
    val fallback = serverImageUrl(connection, preview?.image)?.takeUnless { failedPreview }
    val shown = primary ?: fallback

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column {
            if (shown != null || loading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(176.dp)
                        .background(Color.White)
                        .clickable(enabled = shown != null) { shown?.let { lightbox = it } },
                    contentAlignment = Alignment.Center,
                ) {
                    if (shown != null) {
                        AsyncImage(
                            model = productImageRequest(shown, connection),
                            contentDescription = tr("View photo"),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                            onLoading = { imageLoading = true },
                            onSuccess = { imageLoading = false },
                            onError = {
                                imageLoading = false
                                if (shown == primary) {
                                    failedPrimary = true
                                    if (preview == null && !loading) load()
                                } else {
                                    failedPreview = true
                                }
                            },
                        )
                    }
                    if (imageLoading || (shown == null && loading)) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                }
            }
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    item.title,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                ProductFacts(
                    price = preview?.price ?: item.price,
                    store = preview?.store ?: item.store,
                    rating = item.rating,
                    reviews = item.reviews,
                )
                item.note?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            detailsOpen = true
                            if (preview == null && !loading) load()
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(tr("Details"))
                    }
                    Button(
                        onClick = { openExternal(context, item.url) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(tr("Buy now ↗"))
                    }
                }
            }
        }
    }

    if (detailsOpen) {
        ProductDetailsSheet(
            item = item,
            preview = preview,
            image = shown ?: fallback,
            loading = loading,
            error = error,
            connection = connection,
            onDismiss = { detailsOpen = false },
            onRetry = { load() },
            onOpenImage = { lightbox = it },
        )
    }

    lightbox?.let { url ->
        ProductImageDialog(url = url, connection = connection, onClose = { lightbox = null })
    }
}

@Composable
private fun ProductFacts(price: String?, store: String?, rating: Double?, reviews: Int?) {
    if (price == null && store == null && rating == null) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        price?.let {
            Text(it, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
        }
        store?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
        rating?.let {
            val count = reviews?.let { value -> " ($value)" }.orEmpty()
            Text(
                "★ ${"%.1f".format(it)}$count",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProductDetailsSheet(
    item: ProductCardItem,
    preview: ListingPreviewRecord?,
    image: String?,
    loading: Boolean,
    error: Boolean,
    connection: CompanionConnection,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    onOpenImage: (String) -> Unit,
) {
    val context = LocalContext.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                preview?.title ?: item.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            ProductFacts(
                price = preview?.price ?: item.price,
                store = preview?.store ?: item.store,
                rating = item.rating,
                reviews = item.reviews,
            )
            image?.let {
                AsyncImage(
                    model = productImageRequest(it, connection),
                    contentDescription = tr("View photo"),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 140.dp, max = 280.dp)
                        .background(Color.White, RoundedCornerShape(12.dp))
                        .clickable { onOpenImage(it) }
                        .padding(8.dp),
                )
            }
            if (loading) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(tr("Loading listing…"), style = MaterialTheme.typography.bodySmall)
                }
            }
            if (error) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        tr("Couldn't load the listing details."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onRetry) { Text(tr("Retry")) }
                }
            }
            item.note?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium)
            }
            preview?.description?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            preview?.takeIf { it.fetchedAt > 0 }?.let {
                Text(
                    tr("Cached") + " · " + cachedDate(it.fetchedAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { openExternal(context, item.url) },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(tr("Open in browser"))
                }
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                    Text(tr("Close"))
                }
            }
        }
    }
}

@Composable
private fun ProductImageDialog(url: String, connection: CompanionConnection, onClose: () -> Unit) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            var scale by remember(url) { mutableFloatStateOf(1f) }
            var offset by remember(url) { mutableStateOf(Offset.Zero) }
            AsyncImage(
                model = productImageRequest(url, connection),
                contentDescription = tr("View photo"),
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    }
                    .pointerInput(url) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val next = (scale * zoom).coerceIn(1f, 5f)
                            scale = next
                            offset = if (next == 1f) Offset.Zero else offset + pan
                        }
                    }
                    .pointerInput(url) {
                        detectTapGestures(
                            onDoubleTap = {
                                scale = 1f
                                offset = Offset.Zero
                            },
                        )
                    },
            )
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(10.dp)
                    .background(Color.Black.copy(alpha = 0.45f), CircleShape),
            ) {
                Icon(Icons.Filled.Close, contentDescription = tr("Close"), tint = Color.White)
            }
        }
    }
}

private fun cachedDate(at: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(at))

private fun openExternal(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}
