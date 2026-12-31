package com.example.ui.components

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.local.PortalEntity
import com.example.data.local.PortalType
import com.example.data.remote.PortalUrlHelper
import com.example.localization.LocalAppStrings
import com.example.ui.theme.ErrorRose
import com.example.ui.theme.MonoFamily
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.theme.OnlineEmerald
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import kotlin.random.Random

@Composable
fun AddEditPortalDialog(
    editingPortal: PortalEntity?,
    initialType: PortalType,
    onDismiss: () -> Unit,
    onSaveAndSync: (PortalEntity) -> Unit,
    onSaveOnly: ((PortalEntity) -> Unit)? = null,
    onSaveAndAddAnother: ((PortalEntity) -> Unit)? = null,
    isKurdish: Boolean = false,
) {
    val strings = LocalAppStrings.current
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current

    var selectedType by remember(editingPortal, initialType) {
        mutableStateOf(editingPortal?.type ?: initialType)
    }
    var name by remember(editingPortal) { mutableStateOf(editingPortal?.name.orEmpty()) }
    var serverUrl by remember(editingPortal) { mutableStateOf(editingPortal?.serverUrl.orEmpty()) }
    // Start blank so user can enter ANY MAC format manually freely!
    var macAddress by remember(editingPortal) { mutableStateOf(editingPortal?.macAddress.orEmpty()) }
    var username by remember(editingPortal) { mutableStateOf(editingPortal?.username.orEmpty()) }
    var password by remember(editingPortal) { mutableStateOf(editingPortal?.password.orEmpty()) }
    var epgUrl by remember(editingPortal) { mutableStateOf(editingPortal?.epgUrl.orEmpty()) }
    var deviceSn by remember(editingPortal) { mutableStateOf(editingPortal?.deviceSn.orEmpty()) }
    var deviceId by remember(editingPortal) { mutableStateOf(editingPortal?.deviceId.orEmpty()) }
    var customEndpointPath by remember(editingPortal) { mutableStateOf(editingPortal?.customEndpointPath.orEmpty()) }
    var showAdvancedStb by remember { mutableStateOf(false) }

    var localFileUri by remember(editingPortal) { mutableStateOf(editingPortal?.localFileUri.orEmpty()) }
    var localFileName by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var infoMessage by remember { mutableStateOf<String?>(null) }
    var addedBatchCount by remember { mutableStateOf(0) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            localFileUri = uri.toString()
            localFileName = queryDisplayName(context, uri) ?: uri.lastPathSegment.orEmpty()
            errorMessage = null
        }
    }

    val textFieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = ObsidianBorder,
        focusedContainerColor = ObsidianSurfaceElevated,
        unfocusedContainerColor = ObsidianSurfaceElevated,
        focusedTextColor = TextPrimary,
        unfocusedTextColor = TextPrimary,
        focusedLabelColor = MaterialTheme.colorScheme.primary,
        unfocusedLabelColor = TextSecondary,
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = ObsidianSurface,
            border = BorderStroke(1.dp, ObsidianBorder),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 24.dp),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (editingPortal == null) strings.addNewSource else strings.editSource,
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextPrimary,
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = strings.close,
                            tint = TextSecondary,
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Source type tabs
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val types = listOf(
                        PortalType.STALKER to strings.sourceTypeStalker,
                        PortalType.XTREAM to strings.sourceTypeXtream,
                        PortalType.M3U_URL to strings.sourceTypeM3uUrl,
                        PortalType.M3U_FILE to strings.sourceTypeM3uFile,
                    )
                    types.forEach { (type, label) ->
                        FilterChip(
                            selected = selectedType == type,
                            onClick = {
                                selectedType = type
                                errorMessage = null
                                infoMessage = null
                            },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                                selectedLabelColor = MaterialTheme.colorScheme.primary,
                                containerColor = ObsidianSurfaceElevated,
                                labelColor = TextSecondary,
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selectedType == type,
                                borderColor = ObsidianBorder,
                                selectedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                            modifier = Modifier.testTag("portal_type_${type.name.lowercase()}"),
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; errorMessage = null },
                    label = { Text(strings.portalNameLabel) },
                    placeholder = { Text(strings.portalNameHint) },
                    singleLine = true,
                    colors = textFieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("portal_name_input"),
                )

                Spacer(Modifier.height(12.dp))

                if (selectedType != PortalType.M3U_FILE) {
                    OutlinedTextField(
                        value = serverUrl,
                        onValueChange = { input ->
                            serverUrl = input
                            errorMessage = null
                            // Auto-extract Xtream credentials if a full get.php / player_api.php link is pasted
                            if (selectedType == PortalType.XTREAM && (input.contains("username=") || input.contains("/live/"))) {
                                val parsed = PortalUrlHelper.tryParseXtreamLink(input)
                                if (parsed != null) {
                                    serverUrl = parsed.serverUrl
                                    username = parsed.username
                                    password = parsed.password
                                    infoMessage = strings.smartPasteSuccess
                                }
                            }
                        },
                        label = { Text(strings.serverUrlLabel) },
                        placeholder = { Text(strings.serverUrlHint) },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFamily),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    val pasted = clipboardManager.getText()?.text?.trim().orEmpty()
                                    if (pasted.isNotEmpty()) {
                                        if (selectedType == PortalType.XTREAM) {
                                            val parsed = PortalUrlHelper.tryParseXtreamLink(pasted)
                                            if (parsed != null) {
                                                serverUrl = parsed.serverUrl
                                                username = parsed.username
                                                password = parsed.password
                                                infoMessage = strings.smartPasteSuccess
                                            } else {
                                                serverUrl = pasted
                                            }
                                        } else {
                                            serverUrl = pasted
                                        }
                                        errorMessage = null
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentPaste,
                                    contentDescription = strings.smartPasteLabel,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        },
                        colors = textFieldColors,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("portal_url_input"),
                    )
                    Spacer(Modifier.height(12.dp))
                }

                when (selectedType) {
                    PortalType.STALKER -> {
                        OutlinedTextField(
                            value = macAddress,
                            onValueChange = { input ->
                                // Allow completely free manual entry of any MAC format!
                                macAddress = input
                                errorMessage = null
                            },
                            label = { Text(strings.macAddressLabel) },
                            placeholder = { Text(strings.macAddressHint) },
                            supportingText = {
                                val normalized = PortalUrlHelper.normalizeMacAddress(macAddress)
                                val preview = if (normalized.isNotBlank() && normalized != macAddress.trim()) {
                                    "→ $normalized"
                                } else {
                                    strings.macFormatsHelper
                                }
                                Text(preview, style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                            },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFamily),
                            trailingIcon = {
                                Row {
                                    IconButton(
                                        onClick = {
                                            val pasted = clipboardManager.getText()?.text?.trim().orEmpty()
                                            if (pasted.isNotEmpty()) {
                                                macAddress = PortalUrlHelper.normalizeMacAddress(pasted)
                                                errorMessage = null
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ContentPaste,
                                            contentDescription = strings.smartPasteLabel,
                                            tint = TextSecondary,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                    IconButton(onClick = { macAddress = generateMagMac() }) {
                                        Icon(
                                            imageVector = Icons.Rounded.Casino,
                                            contentDescription = strings.generateMac,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            },
                            colors = textFieldColors,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("portal_mac_input"),
                        )

                        Spacer(Modifier.height(6.dp))

                        // Expandable manual STB fields (SN, Device ID, Custom Path)
                        TextButton(
                            onClick = { showAdvancedStb = !showAdvancedStb },
                            modifier = Modifier.align(Alignment.Start),
                        ) {
                            Icon(
                                imageVector = if (showAdvancedStb) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(strings.advancedStbFields, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        }

                        AnimatedVisibility(visible = showAdvancedStb) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = customEndpointPath,
                                    onValueChange = { customEndpointPath = it },
                                    label = { Text(strings.customPathOptionalLabel) },
                                    placeholder = { Text("/portal.php") },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFamily),
                                    colors = textFieldColors,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = deviceSn,
                                    onValueChange = { deviceSn = it },
                                    label = { Text(strings.deviceSnLabel) },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFamily),
                                    colors = textFieldColors,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = deviceId,
                                    onValueChange = { deviceId = it },
                                    label = { Text(strings.deviceIdLabel) },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFamily),
                                    colors = textFieldColors,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }

                    PortalType.XTREAM -> {
                        OutlinedTextField(
                            value = username,
                            onValueChange = { username = it; errorMessage = null },
                            label = { Text(strings.usernameLabel) },
                            singleLine = true,
                            colors = textFieldColors,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("portal_username_input"),
                        )
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it; errorMessage = null },
                            label = { Text(strings.passwordLabel) },
                            singleLine = true,
                            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                    Icon(
                                        imageVector = if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = null,
                                        tint = TextSecondary,
                                    )
                                }
                            },
                            colors = textFieldColors,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("portal_password_input"),
                        )
                    }

                    PortalType.M3U_URL -> {
                        OutlinedTextField(
                            value = epgUrl,
                            onValueChange = { epgUrl = it },
                            label = { Text(strings.epgUrlOptionalLabel) },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFamily),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            colors = textFieldColors,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    PortalType.M3U_FILE -> {
                        OutlinedButton(
                            onClick = { filePicker.launch(arrayOf("*/*")) },
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("pick_m3u_file_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = strings.pickM3uFile,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = if (localFileUri.isNotBlank()) {
                                strings.fileSelected(localFileName.ifBlank { "playlist.m3u" })
                            } else {
                                strings.noFileSelected
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = epgUrl,
                            onValueChange = { epgUrl = it },
                            label = { Text(strings.epgUrlOptionalLabel) },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFamily),
                            colors = textFieldColors,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                if (infoMessage != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(infoMessage.orEmpty(), style = MaterialTheme.typography.bodySmall, color = OnlineEmerald)
                }

                if (errorMessage != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(errorMessage.orEmpty(), style = MaterialTheme.typography.bodySmall, color = ErrorRose)
                }

                Spacer(Modifier.height(20.dp))

                fun buildValidatedPortal(): PortalEntity? {
                    val trimmedName = name.trim().ifBlank {
                        when (selectedType) {
                            PortalType.STALKER -> "Stalker MAC"
                            PortalType.XTREAM -> "Xtream Portal"
                            PortalType.M3U_URL -> "M3U Playlist"
                            PortalType.M3U_FILE -> localFileName.ifBlank { "Local M3U" }
                        }
                    }
                    val normalizedUrl = if (selectedType != PortalType.M3U_FILE) {
                        PortalUrlHelper.normalizeServerUrl(serverUrl)
                    } else {
                        ""
                    }

                    if (selectedType != PortalType.M3U_FILE && normalizedUrl.isBlank()) {
                        errorMessage = strings.requiredFieldError
                        return null
                    }

                    val normalizedMac = PortalUrlHelper.normalizeMacAddress(macAddress)
                    if (selectedType == PortalType.STALKER && normalizedMac.isBlank()) {
                        errorMessage = strings.requiredFieldError
                        return null
                    }

                    var finalUser = username.trim()
                    var finalPass = password.trim()
                    var finalServer = normalizedUrl
                    if (selectedType == PortalType.XTREAM) {
                        val parsed = PortalUrlHelper.tryParseXtreamLink(serverUrl)
                        if (parsed != null) {
                            finalServer = parsed.serverUrl
                            if (finalUser.isBlank()) finalUser = parsed.username
                            if (finalPass.isBlank()) finalPass = parsed.password
                        }
                        if (finalUser.isBlank() || finalPass.isBlank()) {
                            errorMessage = strings.requiredFieldError
                            return null
                        }
                    }

                    if (selectedType == PortalType.M3U_FILE && localFileUri.isBlank()) {
                        errorMessage = strings.noFileSelected
                        return null
                    }

                    return (editingPortal ?: PortalEntity(
                        name = trimmedName,
                        type = selectedType,
                        serverUrl = finalServer,
                    )).copy(
                        name = trimmedName,
                        type = selectedType,
                        serverUrl = finalServer,
                        macAddress = normalizedMac,
                        username = finalUser,
                        password = finalPass,
                        epgUrl = epgUrl.trim(),
                        localFileUri = localFileUri,
                        deviceSn = deviceSn.trim(),
                        deviceId = deviceId.trim(),
                        customEndpointPath = customEndpointPath.trim(),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, ObsidianBorder),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                    ) {
                        Text(strings.cancel, color = TextSecondary)
                    }
                    Button(
                        onClick = {
                            buildValidatedPortal()?.let(onSaveAndSync)
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier
                            .weight(1.4f)
                            .height(48.dp)
                            .testTag("save_portal_button"),
                    ) {
                        Text(strings.connectAndSync)
                    }
                }
                if (onSaveOnly != null || onSaveAndAddAnother != null) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (onSaveOnly != null) {
                            TextButton(
                                onClick = {
                                    buildValidatedPortal()?.let(onSaveOnly)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("save_portal_only_button"),
                            ) {
                                Text(strings.save, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        if (onSaveAndAddAnother != null && (editingPortal == null || editingPortal.id == 0L)) {
                            OutlinedButton(
                                onClick = {
                                    val built = buildValidatedPortal() ?: return@OutlinedButton
                                    onSaveAndAddAnother(built)
                                    addedBatchCount++
                                    // Keep serverUrl & type so adding more MACs/codes on the same portal is effortless!
                                    name = ""
                                    macAddress = ""
                                    username = ""
                                    password = ""
                                    errorMessage = null
                                    infoMessage = if (isKurdish) {
                                        "پاشەکەوت کرا (#$addedBatchCount)! کۆدی/MAC ی تر بنووسە."
                                    } else {
                                        "Saved (#$addedBatchCount)! Enter the next code or MAC."
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                                modifier = Modifier
                                    .weight(1.4f)
                                    .height(48.dp)
                                    .testTag("save_and_add_another_button"),
                            ) {
                                Text(
                                    text = if (isKurdish) "+ دانەیەکی تر" else "Save & Add +1",
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BulkImportPortalsDialog(
    isKurdish: Boolean,
    onDismiss: () -> Unit,
    onImport: (String) -> Unit,
) {
    val strings = LocalAppStrings.current
    val clipboardManager = LocalClipboardManager.current
    var rawText by remember { mutableStateOf("") }
    val previewList = remember(rawText) {
        if (rawText.isBlank()) emptyList() else PortalUrlHelper.parseBulkPortals(rawText)
    }
    val stalkerCount = previewList.count { it.type == PortalType.STALKER }
    val xtreamCount = previewList.count { it.type == PortalType.XTREAM }
    val m3uCount = previewList.count { it.type == PortalType.M3U_URL }

    val textFieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = ObsidianBorder,
        focusedContainerColor = ObsidianSurfaceElevated,
        unfocusedContainerColor = ObsidianSurfaceElevated,
        focusedTextColor = TextPrimary,
        unfocusedTextColor = TextPrimary,
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = ObsidianSurface,
            border = BorderStroke(1.dp, ObsidianBorder),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 24.dp),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (isKurdish) "هاوردەکردنی بێ سنووری کۆد و لینک" else "Bulk Import Codes & Links",
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary,
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = strings.close, tint = TextSecondary)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (isKurdish) {
                        "هەر دێڕێک پۆرتاڵێک (بێ سنوور):\n• Stalker: http://host:8080/c | 00:1A:79:XX:XX:XX\n• Xtream: http://host:8080 | user | pass  (یان لینکی get.php)\n• M3U: http://host/list.m3u8"
                    } else {
                        "One entry per line (unlimited portals):\n• Stalker: http://host:8080/c | 00:1A:79:XX:XX:XX\n• Xtream: http://host:8080 | user | pass (or full get.php URL)\n• M3U: http://host/list.m3u8"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = rawText,
                    onValueChange = { rawText = it },
                    placeholder = {
                        Text(
                            "http://server1.com:8080/c | 00:1A:79:11:22:33\nhttp://server2.com:8080 | user | pass",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFamily),
                            color = TextTertiary,
                        )
                    },
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFamily),
                    minLines = 5,
                    maxLines = 10,
                    colors = textFieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("bulk_import_input"),
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    TextButton(
                        onClick = {
                            val pasted = clipboardManager.getText()?.text.orEmpty()
                            if (pasted.isNotBlank()) {
                                rawText = if (rawText.isBlank()) pasted else "$rawText\n$pasted"
                            }
                        },
                    ) {
                        Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.smartPasteLabel)
                    }
                    if (previewList.isNotEmpty()) {
                        Text(
                            text = "MAC: $stalkerCount • XT: $xtreamCount • M3U: $m3uCount",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFamily),
                            color = OnlineEmerald,
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, ObsidianBorder),
                        modifier = Modifier.weight(1f).height(48.dp),
                    ) {
                        Text(strings.cancel, color = TextSecondary)
                    }
                    Button(
                        onClick = { onImport(rawText) },
                        enabled = previewList.isNotEmpty(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1.4f)
                            .height(48.dp)
                            .testTag("bulk_import_confirm_button"),
                    ) {
                        Text(
                            if (isKurdish) "زیادکردنی (${previewList.size})" else "Import (${previewList.size})"
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun QuickStreamDialog(
    onDismiss: () -> Unit,
    onPlay: (url: String, title: String) -> Unit,
) {
    val strings = LocalAppStrings.current
    var url by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    val textFieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = ObsidianBorder,
        focusedContainerColor = ObsidianSurfaceElevated,
        unfocusedContainerColor = ObsidianSurfaceElevated,
        focusedTextColor = TextPrimary,
        unfocusedTextColor = TextPrimary,
    )

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = ObsidianSurface,
            border = BorderStroke(1.dp, ObsidianBorder),
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = strings.quickStreamTitle,
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                )
                Spacer(Modifier.height(14.dp))
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it; error = null },
                    label = { Text(strings.quickStreamUrlLabel) },
                    placeholder = { Text("http://.../playlist.m3u8") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFamily),
                    colors = textFieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("quick_stream_url_input"),
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(strings.quickStreamTitleLabel) },
                    singleLine = true,
                    colors = textFieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(error.orEmpty(), style = MaterialTheme.typography.bodySmall, color = ErrorRose)
                }
                Spacer(Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(strings.cancel, color = TextSecondary)
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val normalized = PortalUrlHelper.normalizeServerUrl(url)
                            if (normalized.isBlank()) {
                                error = strings.invalidUrlError
                            } else {
                                onPlay(normalized, title.trim())
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("open_quick_stream_button"),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.openStream)
                    }
                }
            }
        }
    }
}

@Composable
fun PinDialog(
    title: String,
    expectedPin: String? = null,
    onDismiss: () -> Unit,
    onSuccess: (String) -> Unit,
) {
    val strings = LocalAppStrings.current
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = ObsidianSurface,
            border = BorderStroke(1.dp, ObsidianBorder),
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp),
                )
                Spacer(Modifier.height(10.dp))
                Text(title, style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                Spacer(Modifier.height(14.dp))
                OutlinedTextField(
                    value = pin,
                    onValueChange = { if (it.length <= 4 && it.all(Char::isDigit)) { pin = it; error = null } },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    textStyle = MaterialTheme.typography.headlineSmall.copy(fontFamily = MonoFamily),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ObsidianSurfaceElevated, RoundedCornerShape(14.dp))
                        .testTag("pin_input"),
                )
                if (error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(error.orEmpty(), style = MaterialTheme.typography.bodySmall, color = ErrorRose)
                }
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(48.dp),
                    ) {
                        Text(strings.cancel, color = TextSecondary)
                    }
                    Button(
                        onClick = {
                            if (pin.length != 4) {
                                error = strings.requiredFieldError
                                return@Button
                            }
                            if (expectedPin != null && pin != expectedPin) {
                                error = strings.wrongPinError
                                return@Button
                            }
                            onSuccess(pin)
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(48.dp),
                    ) {
                        Text(if (expectedPin != null) strings.unlock else strings.save)
                    }
                }
            }
        }
    }
}

private fun generateMagMac(): String {
    val b1 = Random.nextInt(0, 256)
    val b2 = Random.nextInt(0, 256)
    val b3 = Random.nextInt(0, 256)
    return String.format("00:1A:79:%02X:%02X:%02X", b1, b2, b3)
}

private fun queryDisplayName(context: android.content.Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}
