/* Copyright (C) 2025 LibrePods contributors; Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.presentation.screens
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.n0rthisle.applepods.R
import io.github.n0rthisle.applepods.presentation.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole.Primary
import top.yukonga.miuix.kmp.theme.MiuixTheme
@Immutable
private data class LibraryNotice(val name: String, val version: String, val id: String, val licenses: List<String>)
@Immutable
private data class LicenseDetail(val name: String, val body: String)
private data class LicensesBundle(
    val libraries: List<LibraryNotice> = emptyList(),
    val licenseDetails: Map<String, LicenseDetail> = emptyMap(),
)
@Composable
fun OpenSourceLicensesScreen() {
    val context = LocalContext.current
    val bundle by produceState(LicensesBundle(), context) {
        value = withContext(Dispatchers.IO) {
            val json = context.resources.openRawResource(R.raw.aboutlibraries).bufferedReader().use { JSONObject(it.readText()) }
            val libraries = json.getJSONArray("libraries").let { array ->
                List(array.length()) { i ->
                    val item = array.getJSONObject(i)
                    LibraryNotice(
                        item.optString("name"),
                        item.optString("artifactVersion"),
                        item.optString("uniqueId"),
                        item.optJSONArray("licenses")?.let { ids -> List(ids.length()) { ids.getString(it) } }.orEmpty(),
                    )
                }
            }
            val details = buildMap {
                val licensesObj = json.optJSONObject("licenses") ?: return@buildMap
                val keys = licensesObj.keys()
                while (keys.hasNext()) {
                    val id = keys.next()
                    val license = licensesObj.optJSONObject(id) ?: continue
                    put(
                        id,
                        LicenseDetail(
                            name = license.optString("name").ifBlank { id },
                            body = license.optString("content").takeIf { it.isNotBlank() } ?: license.optString("url").orEmpty(),
                        ),
                    )
                }
            }
            LicensesBundle(libraries, details)
        }
    }
    var selected by remember { mutableStateOf<LibraryNotice?>(null) }
    LazyColumn(contentPadding = secondaryListPadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "header", contentType = "header") {
            Text("第三方组件及许可", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        items(bundle.libraries, key = { it.id }, contentType = { "library" }) { library ->
            StyledListItem(name = library.name, description = "${library.id} · ${library.version}", onClick = { selected = library })
        }
    }
    DetailSheet(
        show = selected != null,
        title = selected?.name,
        onDismiss = { selected = null },
        actions = { GlassAction("关闭", { selected = null }, Modifier.weight(1f), role = Primary) },
    ) {
        Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            selected?.licenses?.forEach { id ->
                val detail = bundle.licenseDetails[id]
                Text(detail?.name ?: id, style = MiuixTheme.textStyles.headline1)
                Text(detail?.body.orEmpty(), style = MiuixTheme.textStyles.body2)
            }
        }
    }
}
