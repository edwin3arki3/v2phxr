package com.v2ray.ang.ui.mobile

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.activity.viewModels
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.AssetUrlCache
import com.v2ray.ang.dto.entities.AssetUrlItem
import com.v2ray.ang.extension.toast
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.extension.toastSuccess
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.mobile.base.HelperBaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.AppDropdownMenuItems
import com.v2ray.ang.ui.mobile.compose.DeleteConfirmDialog
import com.v2ray.ang.ui.mobile.compose.NavigationBarsBottomPadding
import com.v2ray.ang.ui.mobile.compose.SelectListDialog
import com.v2ray.ang.ui.mobile.compose.V2pher
import com.v2ray.ang.ui.mobile.compose.V2pherEyebrow
import com.v2ray.ang.ui.mobile.compose.V2pherOutlineButton
import com.v2ray.ang.ui.mobile.compose.V2pherPageHeader
import com.v2ray.ang.ui.mobile.compose.V2pherPageMargin
import com.v2ray.ang.ui.mobile.compose.V2pherPanel
import com.v2ray.ang.ui.mobile.compose.V2pherPrimaryButton
import com.v2ray.ang.ui.mobile.compose.V2pherProgressLine
import com.v2ray.ang.ui.mobile.compose.V2pherRowDivider
import com.v2ray.ang.ui.mobile.compose.V2pherSelectField
import com.v2ray.ang.ui.mobile.compose.V2pherTextAction
import com.v2ray.ang.ui.mobile.compose.verticalScrollbar
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import com.v2ray.ang.vm.AssetFileMetadata
import com.v2ray.ang.vm.UserAssetUiState
import com.v2ray.ang.vm.UserAssetViewModel
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date

private enum class AddAssetMenuAction(@StringRes val labelRes: Int) {
    File(R.string.menu_item_add_file),
    Url(R.string.menu_item_add_url),
    QRCode(R.string.menu_item_scan_qrcode)
}

private data class AssetDeleteTarget(val guid: String, val name: String) {
    companion object {
        val Saver = listSaver<AssetDeleteTarget?, String>(
            save = { target -> target?.let { listOf(it.guid, it.name) }.orEmpty() },
            restore = { AssetDeleteTarget(it[0], it[1]) },
        )
    }
}

class UserAssetActivity : HelperBaseComponentActivity() {

    private val viewModel: UserAssetViewModel by viewModels()
    private val extDir by lazy { File(Utils.userAssetPath(this)) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }

    @Composable
    override fun ScreenContent() {
        val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
        val geoFilesSource by viewModel.geoFilesSource.collectAsStateWithLifecycle()
        val uiState by viewModel.uiState.collectAsStateWithLifecycle()
        UserAssetScreen(
            uiState = uiState,
            isLoading = isLoading,
            geoFilesSource = geoFilesSource,
            geoFilesSourcesList = AppConfig.GEO_FILES_SOURCES.toList(),
            onBackClick = { finish() },
            onGeoSourceSelected = { value -> viewModel.setGeoFilesSource(value, extDir) },
            onAddFileClick = { showFileChooser() },
            onAddUrlClick = { startActivity(Intent(this, UserAssetUrlActivity::class.java)) },
            onAddQrcodeClick = { importAssetFromQRcode() },
            onDownloadClick = { viewModel.downloadGeoFilesAndRefresh(extDir) },
            onEditAsset = { guid ->
                startActivity(Intent(this, UserAssetUrlActivity::class.java).putExtra("assetId", guid))
            },
            onRemoveAsset = { guid, name ->
                viewModel.removeAsset(guid, name, extDir)
            }
        )
    }

    override fun onResume() {
        super.onResume()
        viewModel.reload(extDir)
    }

    private fun showFileChooser() {
        launchFileChooser { uri ->
            if (uri == null) {
                return@launchFileChooser
            }

            val assetId = Utils.getUuid()
            runCatching {
                val assetItem = AssetUrlItem(
                    getCursorName(uri) ?: uri.toString(),
                    "file"
                )

                val assetList = MmkvManager.decodeAssetUrls()
                if (assetList.any { it.assetUrl.remarks == assetItem.remarks && it.guid != assetId }) {
                    toast(R.string.msg_remark_is_duplicate)
                } else {
                    MmkvManager.encodeAsset(assetId, assetItem)
                    copyFile(uri)
                }
            }.onFailure {
                toastError(R.string.toast_asset_copy_failed)
                MmkvManager.removeAssetUrl(assetId)
            }
        }
    }

    private fun copyFile(uri: Uri): String {
        val targetFile = File(extDir, getCursorName(uri) ?: uri.toString())
        contentResolver.openInputStream(uri).use { inputStream ->
            targetFile.outputStream().use { fileOut ->
                inputStream?.copyTo(fileOut)
                toastSuccess(R.string.toast_success)
                viewModel.reload(extDir)
            }
        }
        return targetFile.path
    }

    private fun getCursorName(uri: Uri): String? = try {
        contentResolver.query(uri, null, null, null, null)?.let { cursor ->
            cursor.run {
                if (moveToFirst()) getString(getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))
                else null
            }.also { cursor.close() }
        }
    } catch (e: Exception) {
        LogUtil.e(AppConfig.TAG, "Failed to get cursor name", e)
        null
    }

    private fun importAssetFromQRcode(): Boolean {
        launchQRCodeScanner { scanResult ->
            if (scanResult != null) {
                importAsset(scanResult)
            }
        }
        return true
    }

    private fun importAsset(url: String?): Boolean {
        try {
            if (!Utils.isValidUrl(url)) {
                toast(R.string.toast_invalid_url)
                return false
            }
            startActivity(
                Intent(this, UserAssetUrlActivity::class.java)
                    .putExtra(UserAssetUrlActivity.ASSET_URL_QRCODE, url)
            )
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to import asset from URL", e)
            return false
        }
        return true
    }
}

/**
 * v2pher: the Asset files page, drawn as the desktop app draws its pages: the page named in big letters, its
 * actions as buttons, where the geo files are fetched from on a panel, and the files as rows parted by lines.
 */
@Composable
internal fun UserAssetScreen(
    uiState: UserAssetUiState,
    isLoading: Boolean,
    geoFilesSource: String,
    geoFilesSourcesList: List<String>,
    onBackClick: () -> Unit,
    onGeoSourceSelected: (String) -> Unit,
    onAddFileClick: () -> Unit,
    onAddUrlClick: () -> Unit,
    onAddQrcodeClick: () -> Unit,
    onDownloadClick: () -> Unit,
    onEditAsset: (String) -> Unit,
    onRemoveAsset: (String, String) -> Unit
) {
    var showAddMenu by rememberSaveable { mutableStateOf(false) }
    var showSourceDialog by rememberSaveable { mutableStateOf(false) }
    var deleteTarget by rememberSaveable(stateSaver = AssetDeleteTarget.Saver) { mutableStateOf<AssetDeleteTarget?>(null) }
    val listState = rememberLazyListState()
    // The source shown is the one stored, or the first when what is stored is none of them
    val shownSource = geoFilesSourcesList.find { it == geoFilesSource } ?: geoFilesSourcesList.firstOrNull()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(V2pher.Ground)
            .statusBarsPadding()
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .verticalScrollbar(listState),
            contentPadding = NavigationBarsBottomPadding()
        ) {
            item(key = "page_header") {
                V2pherPageHeader(
                    eyebrow = when {
                        isLoading -> "WORKING"
                        uiState.assets.size == 1 -> "1 FILE"
                        else -> "${uiState.assets.size} FILES"
                    },
                    title = "Asset files",
                    lead = "The data files the routing rules read: which sites and addresses belong to which " +
                        "country or list. Download them again to bring them up to date.",
                    onBack = onBackClick,
                ) {
                    V2pherPrimaryButton(text = "Download all", onClick = onDownloadClick)
                    Box {
                        V2pherOutlineButton(text = stringResource(R.string.menu_item_add_asset), onClick = { showAddMenu = true })
                        DropdownMenu(
                            expanded = showAddMenu,
                            onDismissRequest = { showAddMenu = false },
                            containerColor = V2pher.SurfaceHigh
                        ) {
                            AppDropdownMenuItems(AddAssetMenuAction.entries, { it.labelRes }) { action ->
                                showAddMenu = false
                                when (action) {
                                    AddAssetMenuAction.File -> onAddFileClick()
                                    AddAssetMenuAction.Url -> onAddUrlClick()
                                    AddAssetMenuAction.QRCode -> onAddQrcodeClick()
                                }
                            }
                        }
                    }
                }
            }
            item(key = "geo_source") {
                V2pherPanel(
                    caption = "SOURCE OF THE GEO FILES",
                    modifier = Modifier.padding(horizontal = V2pherPageMargin)
                ) {
                    Text(
                        text = "Where the geo files are downloaded from. Choosing a source is optional.",
                        color = V2pher.Dim,
                        fontFamily = V2pher.Sans,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    V2pherSelectField(value = shownSource.orEmpty(), onClick = { showSourceDialog = true })
                }
            }
            item(key = "files_caption") {
                Column {
                    V2pherEyebrow(
                        text = "FILES",
                        modifier = Modifier.padding(start = V2pherPageMargin, end = V2pherPageMargin, top = 28.dp, bottom = 10.dp)
                    )
                    V2pherProgressLine(loading = isLoading)
                    if (uiState.assets.isEmpty() && !isLoading) {
                        Text(
                            text = "No asset files yet.",
                            modifier = Modifier.padding(horizontal = V2pherPageMargin, vertical = 16.dp),
                            color = V2pher.Dim,
                            fontFamily = V2pher.Sans,
                            fontSize = 14.sp
                        )
                    }
                }
            }
            itemsIndexed(items = uiState.assets, key = { _, item -> item.guid }) { _, item ->
                UserAssetItem(
                    item = item,
                    fileMetadata = uiState.fileMetadata[item.guid],
                    isDownloading = uiState.downloadingItem == item.assetUrl.remarks,
                    onEdit = { onEditAsset(item.guid) },
                    onDeleteClick = {
                        deleteTarget = AssetDeleteTarget(item.guid, item.assetUrl.remarks)
                    }
                )
                V2pherRowDivider()
            }
        }
    }

    if (showSourceDialog) {
        SelectListDialog(
            title = stringResource(R.string.asset_geo_files_sources),
            options = geoFilesSourcesList,
            optionText = { it },
            selectedOption = shownSource,
            onSelected = { value ->
                showSourceDialog = false
                onGeoSourceSelected(value)
            },
            onDismiss = { showSourceDialog = false },
            showRadio = true
        )
    }

    deleteTarget?.let { asset ->
        DeleteConfirmDialog(
            message = stringResource(R.string.confirm_delete_asset_file),
            itemName = asset.name,
            onConfirm = {
                deleteTarget = null
                onRemoveAsset(asset.guid, asset.name)
            },
            onDismiss = { deleteTarget = null }
        )
    }
}

/** One asset file: its name, its size and date in the mono font, and what can be done with it. */
@Composable
private fun UserAssetItem(
    item: AssetUrlCache,
    fileMetadata: AssetFileMetadata?,
    isDownloading: Boolean = false,
    onEdit: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val propertiesText = if (fileMetadata != null) {
        val fileSize = Formatter.formatFileSize(context, fileMetadata.length)
        val skeleton = if (DateFormat.is24HourFormat(context)) "yMMMdHm" else "yMMMdhm"
        val formattedDate = SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
            .format(Date(fileMetadata.lastModified))
        "$fileSize  •  $formattedDate"
    } else {
        stringResource(R.string.msg_file_not_found)
    }
    val showEditButton = item.assetUrl.locked != true && item.assetUrl.url != "file"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = V2pherPageMargin, end = 10.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.assetUrl.remarks,
                color = V2pher.Text,
                fontFamily = V2pher.Sans,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = propertiesText,
                color = if (fileMetadata != null) V2pher.Dim else V2pher.Yellow,
                fontFamily = V2pher.Mono,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (isDownloading) {
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                    color = V2pher.Green,
                    trackColor = V2pher.Edge
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        if (showEditButton) {
            V2pherTextAction(text = stringResource(R.string.acc_edit), onClick = onEdit)
        }
        V2pherTextAction(text = stringResource(R.string.acc_delete), onClick = onDeleteClick)
    }
}
