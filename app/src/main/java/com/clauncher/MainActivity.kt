package com.clauncher

import android.app.Activity
import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AppItem(
    val label: String,
    val pkg: String,
    val component: ComponentName,
    val icon: ImageBitmap,
)

class MainActivity : ComponentActivity() {
    private var refresh by mutableIntStateOf(0)
    private var homeSignal by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ClauncherTheme {
                val ctx = LocalContext.current
                val view = LocalView.current
                var apps by remember { mutableStateOf<List<AppItem>>(emptyList()) }
                LaunchedEffect(refresh) {
                    val fresh = withContext(Dispatchers.Default) {
                        if (apps.isNotEmpty() && countApps(ctx) == apps.size) null else loadApps(ctx)
                    }
                    if (fresh != null) apps = fresh
                }
                ClauncherHome(
                    apps = apps,
                    homeSignal = homeSignal,
                    onLaunch = { app, bounds -> launchApp(this, view, app, bounds) },
                    onInfo = { app ->
                        startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.pkg}"))
                        )
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh++
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) homeSignal++
    }
}

private fun launcherIntent() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

fun countApps(ctx: Context): Int =
    ctx.packageManager.queryIntentActivities(launcherIntent(), 0)
        .count { it.activityInfo.packageName != ctx.packageName }

fun loadApps(ctx: Context): List<AppItem> {
    val pm = ctx.packageManager
    return pm.queryIntentActivities(launcherIntent(), 0)
        .filter { it.activityInfo.packageName != ctx.packageName }
        .map { ri ->
            AppItem(
                label = ri.loadLabel(pm).toString(),
                pkg = ri.activityInfo.packageName,
                component = ComponentName(ri.activityInfo.packageName, ri.activityInfo.name),
                icon = ri.loadIcon(pm).toBitmap(144, 144).asImageBitmap(),
            )
        }
        .sortedBy { it.label.lowercase() }
}

/** Pixel-style open animation: the app window expands out of the tapped icon. */
fun launchApp(activity: Activity, view: View, app: AppItem, bounds: Rect) {
    val intent = launcherIntent()
        .setComponent(app.component)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
    try {
        val loc = IntArray(2)
        view.getLocationInWindow(loc)
        val opts = ActivityOptions.makeClipRevealAnimation(
            view,
            bounds.left.toInt() - loc[0],
            bounds.top.toInt() - loc[1],
            bounds.width.toInt(),
            bounds.height.toInt(),
        )
        activity.startActivity(intent, opts.toBundle())
    } catch (e: Exception) {
        Toast.makeText(activity, "Can't open ${app.label}", Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun ClauncherTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

fun pickDock(apps: List<AppItem>): List<AppItem> {
    val keys = listOf("dialer", "messag|mms|sms", "chrome", "camera")
    val picked = keys.mapNotNull { k ->
        val r = Regex(k, RegexOption.IGNORE_CASE)
        apps.firstOrNull { r.containsMatchIn(it.pkg) }
    }.distinctBy { it.pkg }
    return (picked + apps.filter { a -> picked.none { it.pkg == a.pkg } }).take(4)
}

@Composable
fun ClauncherHome(
    apps: List<AppItem>,
    homeSignal: Int,
    onLaunch: (AppItem, Rect) -> Unit,
    onInfo: (AppItem) -> Unit,
) {
    var drawerOpen by remember { mutableStateOf(false) }
    LaunchedEffect(homeSignal) { drawerOpen = false }
    BackHandler(drawerOpen) { drawerOpen = false }
    val dock = remember(apps) { pickDock(apps) }
    val launch: (AppItem, Rect) -> Unit = { a, b -> onLaunch(a, b); drawerOpen = false }

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                var total = 0f
                detectVerticalDragGestures(
                    onDragStart = { total = 0f },
                    onDragEnd = { if (total < -120f) drawerOpen = true },
                    onVerticalDrag = { _, d -> total += d },
                )
            }
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            Spacer(Modifier.height(48.dp))
            AtAGlance()
            Spacer(Modifier.weight(1f))
            Surface(
                shape = RoundedCornerShape(36.dp),
                color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.8f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    dock.forEach { AppIcon(it, false, Color.Unspecified, launch, onInfo) }
                }
            }
            Surface(
                onClick = { drawerOpen = true },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp).height(56.dp),
            ) {
                Row(
                    Modifier.padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Search, contentDescription = null)
                    Spacer(Modifier.width(12.dp))
                    Text("Search apps", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        AnimatedVisibility(
            visible = drawerOpen,
            enter = slideInVertically { it / 2 } + fadeIn(),
            exit = slideOutVertically { it / 2 } + fadeOut(),
        ) {
            Drawer(apps, launch, onInfo) { drawerOpen = false }
        }
    }
}

@Composable
fun AtAGlance() {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) { now = System.currentTimeMillis(); delay(1000) }
    }
    val minute = now / 60000
    val time = remember(minute) { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(now)) }
    val date = remember(minute) { SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(Date(now)) }
    val shadow = Shadow(Color.Black.copy(alpha = 0.35f), blurRadius = 8f)
    Column {
        Text(time, fontSize = 72.sp, fontWeight = FontWeight.Light, color = Color.White,
            style = TextStyle(shadow = shadow))
        Text(date, fontSize = 18.sp, color = Color.White, style = TextStyle(shadow = shadow))
    }
}

@Composable
fun Drawer(
    apps: List<AppItem>,
    onLaunch: (AppItem, Rect) -> Unit,
    onInfo: (AppItem) -> Unit,
    onClose: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val list = remember(apps, query) {
        if (query.isBlank()) apps else apps.filter { it.label.contains(query, ignoreCase = true) }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f)) {
        Column(Modifier.systemBarsPadding().imePadding().padding(horizontal = 12.dp)) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .pointerInput(Unit) {
                        var t = 0f
                        detectVerticalDragGestures(
                            onDragStart = { t = 0f },
                            onDragEnd = { if (t > 80f) onClose() },
                            onVerticalDrag = { _, d -> t += d },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f), CircleShape)
                )
            }
            TextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search apps") },
                singleLine = true,
                shape = CircleShape,
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                contentPadding = PaddingValues(vertical = 12.dp),
                modifier = Modifier.weight(1f),
            ) {
                items(list, key = { it.component.flattenToString() }) {
                    AppIcon(it, true, MaterialTheme.colorScheme.onSurface, onLaunch, onInfo)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppIcon(
    app: AppItem,
    showLabel: Boolean,
    labelColor: Color,
    onLaunch: (AppItem, Rect) -> Unit,
    onInfo: (AppItem) -> Unit,
) {
    var bounds by remember { mutableStateOf(Rect.Zero) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.86f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "iconScale",
    )
    Column(
        Modifier
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onClick = { onLaunch(app, bounds) },
                onLongClick = { onInfo(app) },
            )
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            bitmap = app.icon,
            contentDescription = app.label,
            modifier = Modifier
                .size(56.dp)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .onGloballyPositioned { bounds = it.boundsInWindow() },
        )
        if (showLabel) {
            Text(
                app.label,
                color = labelColor,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}
