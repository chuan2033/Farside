package hook.HyperBackscreen.ui.about

import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import hook.HyperBackscreen.ui.components.DetailPageScaffold
import hook.HyperBackscreen.ui.components.LocalUiFeedback
import hook.HyperBackscreen.ui.components.TopBarTabs
import hook.HyperBackscreen.ui.theme.currentAppColors
import hook.HyperBackscreen.ui.theme.HomeUiTokens
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import hook.HyperBackscreen.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleClip
import top.yukonga.miuix.kmp.theme.MiuixTheme


private val CardCornerRadius = HomeUiTokens.CornerLarge
private val QrBlockCornerRadius = HomeUiTokens.CornerCard
private val ButtonCornerRadius = 26.dp
private val ButtonHeight = 52.dp

private fun donateQrRes(index: Int): Int = if (index == 0) R.drawable.qr_wechat else R.drawable.qr_alipay

private fun donateQrFileName(index: Int): String =
    if (index == 0) "farside_wechat_qr.png" else "farside_alipay_qr.jpg"

@Composable
internal fun DonatePage(onBack: () -> Unit) {
    val tabs = listOf(
        stringResource(R.string.about_donate_wechat),
        stringResource(R.string.about_donate_alipay)
    )
    var selectedIndex by rememberSaveable { mutableStateOf(0) }
    val context = LocalContext.current
    val resources = LocalResources.current
    val feedback = LocalUiFeedback.current
    val scope = rememberCoroutineScope()

    val isWeChat = selectedIndex == 0
    // 品牌渐变来自 AppColors：微信绿 / 支付宝蓝，深色模式下已压暗一档。
    val colors = currentAppColors
    val cardTop = if (isWeChat) colors.weChatTop else colors.alipayTop
    val cardBottom = if (isWeChat) colors.weChatBottom else colors.alipayBottom

    fun saveQr() {
        val res = donateQrRes(selectedIndex)
        val fileName = donateQrFileName(selectedIndex)
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                QrActions.saveToGallery(context, res, fileName)
            }
            // 和其它页面一样用底部 Snackbar 报结果。
            val message = resources.getString(
                if (saved) R.string.about_donate_saved else R.string.about_donate_save_failed
            )
            if (feedback != null) feedback.show(message)
            else Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }

    DetailPageScaffold(
        title = stringResource(R.string.about_donate_title),
        onBack = onBack,
        // 微信 / 支付宝切换的是整页内容：标签栏并进顶栏玻璃里，二维码卡片从它下面滑过。
        topBarBottom = {
            TopBarTabs(
                tabs = tabs,
                selectedIndex = selectedIndex,
                onSelect = { selectedIndex = it },
            )
        },
    ) {
        item {
            DonationCard(
                topColor = cardTop,
                bottomColor = cardBottom,
                contentColor = colors.onDonateBrand,
                qrBackground = colors.qrBackground,
                qrRes = donateQrRes(selectedIndex),
                name = stringResource(R.string.about_donate_name)
            )
        }
        item {
            Spacer(Modifier.height(24.dp))
        }
        item {
            DonateButton(
                label = stringResource(R.string.about_donate_save_qr),
                containerColor = cardTop,
                contentColor = colors.onDonateBrand,
                onClick = { saveQr() }
            )
        }
    }
}

/** 赞赏卡片：渐变底、白色二维码块、署名。轮廓与 miuix 卡片相同的平滑圆角。 */
@Composable
private fun DonationCard(
    topColor: Color,
    bottomColor: Color,
    contentColor: Color,
    qrBackground: Color,
    qrRes: Int,
    name: String
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .squircleClip(CardCornerRadius)
            .background(Brush.verticalGradient(listOf(topColor, bottomColor)))
            .padding(horizontal = 20.dp, vertical = 22.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .squircleClip(QrBlockCornerRadius)
                    .background(qrBackground)
                    .padding(18.dp),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = qrRes),
                    contentDescription = stringResource(R.string.about_donate_qr_description),
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f),
                    contentScale = ContentScale.Fit
                )
            }
            Spacer(Modifier.height(18.dp))
            Text(
                text = name,
                modifier = Modifier.fillMaxWidth(),
                color = contentColor,
                style = MiuixTheme.textStyles.title3,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun DonateButton(
    label: String,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit
) {
    // 用 miuix Button：自带按压反馈与 Button 语义，颜色沿用当前收款方式的品牌色；文字颜色由按钮下发。
    Button(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(ButtonHeight),
        cornerRadius = ButtonCornerRadius,
        colors = ButtonDefaults.buttonColors(
            color = containerColor,
            contentColor = contentColor
        )
    ) {
        Text(text = label, style = MiuixTheme.textStyles.button)
    }
}
