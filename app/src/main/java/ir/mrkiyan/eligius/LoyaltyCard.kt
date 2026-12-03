package ir.mrkiyan.eligius

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.mrkiyan.eligius.api.RetrofitClient
import ir.mrkiyan.eligius.api.model.ApiResponse
import ir.mrkiyan.eligius.api.model.CreditsData
import ir.mrkiyan.eligius.api.model.ReferralData
import kotlinx.coroutines.launch
import retrofit2.Response

/**
 * P9.2.4: loyalty wallet + referral card for the Account screen.
 * Shows the invite code (with copy/share) and the credit balance with a few
 * recent ledger events. Fetches from /referrals/me and /credits/me.
 */
@Composable
fun LoyaltyCard() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var referral by remember { mutableStateOf<ReferralData?>(null) }
    var credits by remember { mutableStateOf<CreditsData?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var bindOpen by remember { mutableStateOf(false) }
    var bindCode by remember { mutableStateOf("") }
    var bindMsg by remember { mutableStateOf<String?>(null) }

    fun load() {
        scope.launch {
            runCatching {
                val r: Response<ApiResponse<ReferralData>> = RetrofitClient.loyaltyApi.getReferral()
                if (r.isSuccessful) {
                    referral = r.body()?.data
                }
                val c: Response<ApiResponse<CreditsData>> = RetrofitClient.loyaltyApi.getCredits()
                if (c.isSuccessful) {
                    credits = c.body()?.data
                }
                if (!r.isSuccessful && !c.isSuccessful) {
                    error = "خطا در دریافت اطلاعات اعتبار/دعوت"
                } else {
                    error = null
                }
            }.onFailure { error = "خطای شبکه: ${it.message}" }
        }
    }

    LaunchedEffect(Unit) { load() }

    val c = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AppCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "دعوت دوستان",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = c.primary
                )
                Text(
                    "برای هر دوستی که با کد شما ثبت‌نام کند و اولین اشتراک پولی خود را بخرد، ۵۰٬۰۰۰ تومان اعتبار به شما و ۳۰٬۰۰۰ تومان به او تعلق می‌گیرد.",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.onSurfaceVariant
                )
                referral?.let { ref ->
                    if (ref.code.isNotBlank()) {
                        Row(
                            Modifier.fillMaxWidth().background(c.surfaceContainerHigh, RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                ref.code,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                color = c.primary
                            )
                            Spacer(Modifier.width(10.dp))
                            TextButton(onClick = {
                                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("referral", ref.code))
                                Toast.makeText(ctx, "کد دعوت کپی شد", Toast.LENGTH_SHORT).show()
                            }) { Text("کپی") }
                        }
                        Text(
                            "دعوت‌های موفق: ${ref.totalInvited} — پاداش‌گرفته: ${ref.rewardedCount}",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.onSurfaceVariant
                        )
                    }
                } ?: Text(
                    "در حال دریافت کد دعوت…",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.onSurfaceVariant
                )
                TextButton(onClick = { bindOpen = true }) { Text("دارم کد دعوت از دوستم؟") }
            }
        }

        AppCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "اعتبار من",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = c.primary
                )
                credits?.let { cr ->
                    Text(
                        "${JalaliDate.toFaDigits((cr.balanceIrt / 10).toString())} تومان",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = c.onSurface
                    )
                    Text(
                        "در پرداخت‌ها تا ۲۰٪ مبلغ قابل استفاده است.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.onSurfaceVariant
                    )
                    cr.recent.take(3).forEach { ev ->
                        val sign = if (ev.amount < 0) "−" else "+"
                        val label = when (ev.type) {
                            "purchase_cashback" -> "بازگشت خرید"
                            "referral_bonus" -> "پاداش دعوت"
                            "redeem" -> "استفاده در خرید"
                            else -> ev.type
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(label, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                            Text(
                                "$sign ${JalaliDate.toFaDigits((kotlin.math.abs(ev.amount) / 10).toString())} تومان",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (ev.amount < 0) c.error else c.primary
                            )
                        }
                    }
                } ?: Text(
                    "در حال دریافت موجودی…",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.onSurfaceVariant
                )
            }
        }

        if (bindOpen) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { bindOpen = false },
                title = { Text("کد دعوت دوستم", fontWeight = FontWeight.Bold) },
                text = {
                    Column {
                        Text("اگر دوست شما کد دعوت دارد، آن را وارد کنید:")
                        Spacer(Modifier.height(8.dp))
                        androidx.compose.material3.OutlinedTextField(
                            value = bindCode,
                            onValueChange = { bindCode = it.take(12).uppercase() },
                            singleLine = true,
                            placeholder = { Text("مثلاً ABC123") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        bindMsg?.let {
                            Spacer(Modifier.height(6.dp))
                            Text(it, style = MaterialTheme.typography.bodySmall, color = if (it.startsWith("خطا")) c.error else c.primary)
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        scope.launch {
                            runCatching {
                                val res = RetrofitClient.loyaltyApi.bindReferral(mapOf("code" to bindCode))
                                if (res.isSuccessful) {
                                    bindMsg = "کد دعوت اعمال شد ✓"
                                    bindOpen = false
                                    load()
                                } else {
                                    bindMsg = "خطا: ${RetrofitClient.errorMessage(res) ?: "کد نامعتبر"}"
                                }
                            }.onFailure { bindMsg = "خطای شبکه: ${it.message}" }
                        }
                    }) { Text("اعمال", fontWeight = FontWeight.Bold) }
                },
                dismissButton = {
                    TextButton(onClick = { bindOpen = false }) { Text("انصراف") }
                }
            )
        }

        error?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = c.error, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }
    }
}
