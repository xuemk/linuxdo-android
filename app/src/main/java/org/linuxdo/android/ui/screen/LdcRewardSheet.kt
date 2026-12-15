package org.linuxdo.android.ui.screen

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import java.math.BigDecimal
import kotlinx.coroutines.launch
import org.linuxdo.android.net.LdcRewardResult
import org.linuxdo.android.net.LdcRewardService
import org.linuxdo.android.net.LdcRewardTarget
import org.linuxdo.android.ui.design.IosActivityIndicator
import org.linuxdo.android.ui.design.IosTheme
import org.linuxdo.android.ui.design.UserAvatar
import org.linuxdo.android.ui.design.sheetScrollable

/** 帖内打赏需要的能力，由宿主（AppShell → TopicDetailScreen）注入，楼层菜单按需取用。 */
data class LdcRewardActions(
    val maskedClientId: suspend () -> String?,
    val saveCredentials: suspend (clientId: String, clientSecret: String) -> Boolean,
    val clearCredentials: suspend () -> Boolean,
    val cooldownSeconds: (LdcRewardTarget) -> Long?,
    val distribute: suspend (LdcRewardTarget, BigDecimal, String?) -> LdcRewardResult,
    val openUrl: (String) -> Unit,
)

internal val LocalLdcRewardActions = compositionLocalOf<LdcRewardActions?> { null }

private val QUICK_AMOUNTS = listOf(1, 5, 10, 20, 50)
private const val REMARK_MAX_LENGTH = 50

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LdcRewardSheet(
    target: LdcRewardTarget,
    actions: LdcRewardActions,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var submitting by remember { mutableStateOf(false) }
    // 提交中禁止下滑关闭，避免请求已发出却看不到结果。
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { value -> value != SheetValue.Hidden || !submitting },
    )
    var maskedClientId by remember { mutableStateOf<String?>(null) }
    var credentialsLoaded by remember { mutableStateOf(false) }
    var editingCredentials by remember { mutableStateOf(false) }
    var selectedQuick by rememberSaveable { mutableStateOf<Int?>(null) }
    var customAmount by rememberSaveable { mutableStateOf("") }
    var remark by rememberSaveable { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var confirmAmount by remember { mutableStateOf<BigDecimal?>(null) }

    LaunchedEffect(Unit) {
        maskedClientId = actions.maskedClientId()
        credentialsLoaded = true
        editingCredentials = maskedClientId == null
    }

    val amount: BigDecimal? = selectedQuick?.let { BigDecimal(it) } ?: parseRewardAmount(customAmount)
    val amountValid = amount != null && amount >= LdcRewardService.MIN_AMOUNT && amount <= LdcRewardService.MAX_AMOUNT

    ModalBottomSheet(
        onDismissRequest = { if (!submitting) onDismiss() },
        sheetState = sheetState,
        containerColor = IosTheme.colors.groupedBackground,
        dragHandle = null,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .sheetScrollable()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "✕",
                    color = IosTheme.colors.secondaryLabel,
                    style = IosTheme.type.title3,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = !submitting, onClick = onDismiss)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
                Text(
                    "打赏 LDC",
                    style = IosTheme.type.headline,
                    fontWeight = FontWeight.SemiBold,
                    color = IosTheme.colors.label,
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                )
                if (maskedClientId != null && !editingCredentials) {
                    Text(
                        "凭据设置",
                        style = IosTheme.type.footnote,
                        color = IosTheme.colors.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(enabled = !submitting) { editingCredentials = true }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                UserAvatar(
                    avatarUrl = target.avatarUrl,
                    username = target.username,
                    modifier = Modifier.size(40.dp),
                    cornerRadius = 20.dp,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(target.displayName, style = IosTheme.type.body, fontWeight = FontWeight.SemiBold, color = IosTheme.colors.label)
                    Text("@${target.username}", style = IosTheme.type.footnote, color = IosTheme.colors.secondaryLabel)
                }
            }

            if (!credentialsLoaded) {
                Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                    IosActivityIndicator(diameter = 20.dp)
                }
            } else if (editingCredentials) {
                LdcRewardCredentialsForm(
                    configured = maskedClientId != null,
                    maskedClientId = maskedClientId,
                    onOpenMerchant = { actions.openUrl(LdcRewardService.MERCHANT_CONSOLE_URL) },
                    onSave = { clientId, clientSecret ->
                        scope.launch {
                            if (actions.saveCredentials(clientId, clientSecret)) {
                                maskedClientId = actions.maskedClientId()
                                editingCredentials = false
                                Toast.makeText(context, "凭据已加密保存", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, "保存失败：请检查填写内容或稍后重试", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    onClear = {
                        scope.launch {
                            actions.clearCredentials()
                            maskedClientId = null
                            Toast.makeText(context, "已清除打赏凭据", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onCancel = if (maskedClientId != null) ({ editingCredentials = false }) else null,
                )
            } else {
                Text("选择金额", style = IosTheme.type.subheadline, fontWeight = FontWeight.Medium, color = IosTheme.colors.label)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    QUICK_AMOUNTS.forEach { value ->
                        val selected = selectedQuick == value
                        Box(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) IosTheme.colors.accent.copy(alpha = 0.14f) else IosTheme.colors.card)
                                .border(
                                    1.dp,
                                    if (selected) IosTheme.colors.accent else IosTheme.colors.separator.copy(alpha = 0.4f),
                                    RoundedCornerShape(10.dp),
                                )
                                .clickable(enabled = !submitting) {
                                    selectedQuick = value
                                    customAmount = ""
                                    errorMessage = null
                                }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "$value",
                                style = IosTheme.type.subheadline,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) IosTheme.colors.accent else IosTheme.colors.label,
                            )
                        }
                    }
                }
                RewardTextField(
                    value = customAmount,
                    onValueChange = { input ->
                        if (input.isEmpty() || REWARD_AMOUNT_INPUT.matches(input)) {
                            customAmount = input
                            selectedQuick = null
                            errorMessage = null
                        }
                    },
                    placeholder = "自定义金额（${LdcRewardService.MIN_AMOUNT} - ${LdcRewardService.MAX_AMOUNT.toPlainString()} LDC）",
                    keyboardType = KeyboardType.Decimal,
                    enabled = !submitting,
                )
                RewardTextField(
                    value = remark,
                    onValueChange = { if (it.length <= REMARK_MAX_LENGTH) remark = it },
                    placeholder = "打赏留言（可选，最多 $REMARK_MAX_LENGTH 字）",
                    enabled = !submitting,
                )
                errorMessage?.let { Text(it, style = IosTheme.type.footnote, color = IosTheme.colors.destructive) }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (amountValid && !submitting) IosTheme.colors.accent else IosTheme.colors.accent.copy(alpha = 0.35f))
                        .clickable(enabled = amountValid && !submitting) {
                            val remaining = actions.cooldownSeconds(target)
                            if (remaining != null) {
                                errorMessage = "刚刚已打赏过这条楼层，请 $remaining 秒后再试"
                            } else {
                                confirmAmount = amount
                            }
                        }
                        .padding(vertical = 13.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (submitting) {
                        IosActivityIndicator(diameter = 18.dp)
                    } else {
                        Text(
                            if (amountValid) "打赏 ${amount!!.stripTrailingZeros().toPlainString()} LDC" else "请选择或输入金额",
                            style = IosTheme.type.body,
                            fontWeight = FontWeight.SemiBold,
                            color = androidx.compose.ui.graphics.Color.White,
                        )
                    }
                }
                Text(
                    "使用本账号保存的商户凭据（${maskedClientId.orEmpty()}）向对方转出积分，仅在你确认后发送一次请求。",
                    style = IosTheme.type.caption,
                    color = IosTheme.colors.secondaryLabel,
                )
            }
        }
    }

    confirmAmount?.let { pending ->
        val amountText = pending.stripTrailingZeros().toPlainString()
        AlertDialog(
            onDismissRequest = { confirmAmount = null },
            title = { Text("确认打赏") },
            text = { Text("确认打赏 $amountText LDC 给 @${target.username}？积分转出后无法撤回。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmAmount = null
                    if (submitting) return@TextButton
                    submitting = true
                    errorMessage = null
                    scope.launch {
                        val result = actions.distribute(target, pending, remark.trim().ifEmpty { null })
                        submitting = false
                        when (result) {
                            is LdcRewardResult.Success -> {
                                Toast.makeText(context, "已打赏 $amountText LDC 给 @${target.username}", Toast.LENGTH_SHORT).show()
                                onDismiss()
                            }
                            // 失败时保留已填写的金额与留言，方便直接重试。
                            is LdcRewardResult.Failure -> errorMessage = result.message
                        }
                    }
                }) { Text("确认打赏", color = IosTheme.colors.accent) }
            },
            dismissButton = { TextButton(onClick = { confirmAmount = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun LdcRewardCredentialsForm(
    configured: Boolean,
    maskedClientId: String?,
    onOpenMerchant: () -> Unit,
    onSave: (String, String) -> Unit,
    onClear: () -> Unit,
    onCancel: (() -> Unit)?,
) {
    var clientId by remember { mutableStateOf("") }
    var clientSecret by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            if (configured) "当前凭据：$maskedClientId。重新填写将覆盖保存。" else "首次打赏需要填写 LINUX DO Credit 商户应用的 Client ID 与 Client Secret。",
            style = IosTheme.type.footnote,
            color = IosTheme.colors.secondaryLabel,
        )
        Text(
            "凭据只加密保存在本机、按当前账号隔离，不会上传到论坛主站，也不会写入日志。",
            style = IosTheme.type.caption,
            color = IosTheme.colors.secondaryLabel,
        )
        Text(
            "前往 credit.linux.do 创建商户应用 ›",
            style = IosTheme.type.footnote,
            color = IosTheme.colors.accent,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable(onClick = onOpenMerchant)
                .padding(vertical = 4.dp),
        )
        RewardTextField(value = clientId, onValueChange = { clientId = it }, placeholder = "Client ID")
        RewardTextField(value = clientSecret, onValueChange = { clientSecret = it }, placeholder = "Client Secret", secret = true)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (configured) {
                TextButton(onClick = onClear) { Text("清除凭据", color = IosTheme.colors.destructive) }
            }
            Spacer(Modifier.weight(1f))
            onCancel?.let { cancel -> TextButton(onClick = cancel) { Text("取消", color = IosTheme.colors.secondaryLabel) } }
            TextButton(
                onClick = { onSave(clientId, clientSecret) },
                enabled = clientId.isNotBlank() && clientSecret.isNotBlank(),
            ) { Text("加密保存", color = IosTheme.colors.accent) }
        }
    }
}

@Composable
private fun RewardTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    keyboardType: KeyboardType = KeyboardType.Text,
    secret: Boolean = false,
    enabled: Boolean = true,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(IosTheme.colors.card)
            .padding(horizontal = 12.dp, vertical = 11.dp),
    ) {
        if (value.isEmpty()) {
            Text(placeholder, style = IosTheme.type.body, color = IosTheme.colors.tertiaryLabel)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = true,
            textStyle = IosTheme.type.body.copy(color = IosTheme.colors.label),
            keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else keyboardType),
            visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            cursorBrush = SolidColor(IosTheme.colors.accent),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private val REWARD_AMOUNT_INPUT = Regex("^\\d{0,5}(\\.\\d{0,2})?$")

private fun parseRewardAmount(input: String): BigDecimal? =
    input.trim().takeIf { it.isNotEmpty() && it != "." }?.let { runCatching { BigDecimal(it) }.getOrNull() }
