package com.ameer.amizok.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import com.ameer.amizok.data.AmizokApiClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

private suspend fun <T> advertiserResult(action: suspend () -> T): Result<T> = try {
    Result.success(action())
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    Result.failure(error)
}

private fun advertiserStatusLabel(status: String): String = when (status) {
    "pending" -> "قيد مراجعة الحساب"
    "approved" -> "معتمد"
    "rejected" -> "مرفوض"
    "pending_review" -> "بانتظار مراجعة الإعلان"
    "pending_payment" -> "بانتظار الدفع"
    "active" -> "نشطة"
    "paused" -> "متوقفة"
    "completed" -> "منتهية"
    else -> "غير محددة"
}

@Composable
internal fun AdvertiserDashboard(api: AmizokApiClient, enabled: Boolean, isAdmin: Boolean) {
    val scope = rememberCoroutineScope()
    var profile by remember { mutableStateOf<JSONObject?>(null) }
    var campaigns by remember { mutableStateOf<org.json.JSONArray?>(null) }
    var adminData by remember { mutableStateOf<JSONObject?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var businessName by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var contactUrl by remember { mutableStateOf("") }
    var businessProvince by remember { mutableStateOf("all_iraq") }
    var businessProvinceExpanded by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var mediaUrl by remember { mutableStateOf("") }
    var mediaType by remember { mutableStateOf("image") }
    var destinationUrl by remember { mutableStateOf("") }
    var contactPhone by remember { mutableStateOf("") }
    var targetProvince by remember { mutableStateOf("all_iraq") }
    var targetProvinceExpanded by remember { mutableStateOf(false) }
    var packageDays by remember { mutableIntStateOf(7) }
    var paymentAmounts by remember { mutableStateOf(mapOf<String,String>()) }
    var campaignPrices by remember { mutableStateOf(mapOf<String,String>()) }
    var expenseAmount by remember { mutableStateOf("") }
    var expenseCategory by remember { mutableStateOf("") }
    var expenseNote by remember { mutableStateOf("") }
    var paymentMethod by remember { mutableStateOf("cash") }
    var paymentMethodExpanded by remember { mutableStateOf(false) }

    suspend fun refresh() {
        if (refreshing) return
        refreshing = true
        try {
            val own = api.advertiserProfile()
            profile = own.optJSONObject("profile")
            campaigns = own.optJSONArray("campaigns")
            if (isAdmin) adminData = api.adminAdvertising()
        } finally {
            refreshing = false
        }
    }
    LaunchedEffect(enabled, isAdmin) {
        if (enabled) {
            try {
                refresh()
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                message = error.message ?: "تعذر تحميل بيانات المعلنين."
            }
        }
    }
    val mediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            try {
                advertiserResult {
                    val uploaded = api.uploadAdvertiserMedia(uri)
                    mediaUrl = uploaded.optString("mediaUrl")
                    mediaType = uploaded.optString("mediaType", "image")
                    message = "تم رفع ملف الإعلان بنجاح."
                }.onFailure { message = it.message ?: "تعذر رفع ملف الإعلان." }
            } finally {
                busy = false
            }
        }
    }
    if (!enabled) return

    Column(
        Modifier.fillMaxWidth().padding(top = 16.dp)
            .background(
                Brush.verticalGradient(listOf(Color(0xFF172633), Color(0xFF0D141D), Color(0xFF101923))),
                RoundedCornerShape(24.dp)
            )
            .border(1.dp, Color(0xFF31505F), RoundedCornerShape(24.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Row(
            Modifier.fillMaxWidth()
                .background(
                    Brush.horizontalGradient(listOf(Color(0xFF1C3948), Color(0xFF15232F))),
                    RoundedCornerShape(18.dp)
                )
                .border(1.dp, Color(0xFF3B6572), RoundedCornerShape(18.dp))
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Image(
                painter = painterResource(com.ameer.amizok.R.drawable.amizok_logo),
                contentDescription = "شعار AMIZOK",
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(46.dp)
                    .background(Color(0xFF36E8E3).copy(alpha = 0.13f), RoundedCornerShape(13.dp))
                    .border(1.dp, Color(0xFF36E8E3).copy(alpha = 0.45f), RoundedCornerShape(13.dp))
                    .padding(2.dp)
                    .clip(RoundedCornerShape(11.dp))
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("AMIZOK BUSINESS", color = Color(0xFF65E6B8), fontSize = 9.sp,
                    fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp)
                Text("مركز المعلنين", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("إعلانات لجميع المحافظات العراقية", color = Color(0xFFB5C5D1), fontSize = 10.sp)
            }
        }
        if (busy) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = Color(0xFF36E8E3),
                trackColor = Color(0xFF263744)
            )
        }
        message?.let {
            Surface(
                color = Color(0xFF202C32),
                shape = RoundedCornerShape(13.dp),
                border = BorderStroke(1.dp, Color(0xFF3B5962))
            ) {
                Text(it, color = Color(0xFFFFD28A), fontSize = 11.sp,
                    modifier = Modifier.fillMaxWidth().padding(11.dp))
            }
        }

        if (profile == null || profile?.optString("status") == "rejected") {
            Text("طلب اعتماد نشاطك التجاري", color = Color.White, fontWeight = FontWeight.Bold)
            OutlinedTextField(businessName,{businessName=it},label={Text("اسم الشركة أو المحل")},modifier=Modifier.fillMaxWidth(),singleLine=true)
            OutlinedTextField(category,{category=it},label={Text("مجال النشاط")},modifier=Modifier.fillMaxWidth(),singleLine=true)
            OutlinedTextField(phone,{phone=it},label={Text("رقم الهاتف")},modifier=Modifier.fillMaxWidth(),singleLine=true)
            OutlinedTextField(contactUrl,{contactUrl=it},label={Text("رابط التواصل (اختياري)")},modifier=Modifier.fillMaxWidth(),singleLine=true)
            Box(Modifier.fillMaxWidth()) {
                OutlinedButton(onClick={businessProvinceExpanded=true},modifier=Modifier.fillMaxWidth()) {
                    Text("موقع النشاط: " + adProvinceLabel(businessProvince))
                }
                DropdownMenu(expanded=businessProvinceExpanded,onDismissRequest={businessProvinceExpanded=false}) {
                    iraqiAdProvinces.forEach { (code,label) -> DropdownMenuItem(text={Text(label)},onClick={businessProvince=code;businessProvinceExpanded=false}) }
                }
            }
            Button(enabled=!busy && businessName.isNotBlank() && category.isNotBlank() && phone.isNotBlank(),onClick={
                scope.launch { busy=true; try {
                    advertiserResult {
                        api.applyAdvertiser(businessName,category,phone,contactUrl,businessProvince)
                        message="استلمنا طلبك. سيظهر إنشاء الحملات بعد موافقة الإدارة."
                        refresh()
                    }.onFailure { message=it.message ?: "تعذر إرسال الطلب." }
                } finally { busy=false } }
            },modifier=Modifier.fillMaxWidth()) { Text("إرسال طلب اعتماد المعلن") }
        } else {
            val status = profile?.optString("status").orEmpty()
            Surface(
                color = if(status=="approved") Color(0xFF16352F) else Color(0xFF352B1B),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, if(status=="approved") Color(0xFF4D9E81) else Color(0xFF8B7040))
            ) {
                Text("حالة حساب المعلن: " + advertiserStatusLabel(status),
                    color=if(status=="approved") Color(0xFF8BE0A2) else Color(0xFFFFD28A),
                    fontWeight=FontWeight.SemiBold, fontSize=12.sp,
                    modifier=Modifier.padding(horizontal=12.dp, vertical=8.dp))
            }
            profile?.optString("review_note")?.takeIf { it.isNotBlank() }?.let { Text("ملاحظة الإدارة: " + it,color=Color.LightGray,fontSize=11.sp) }
            if (status == "approved") {
                Text("إنشاء حملة إعلانية",color=Color.White,fontWeight=FontWeight.Bold)
                OutlinedTextField(title,{title=it},label={Text("عنوان الإعلان")},modifier=Modifier.fillMaxWidth(),singleLine=true)
                OutlinedTextField(description,{description=it},label={Text("وصف الإعلان")},modifier=Modifier.fillMaxWidth())
                OutlinedButton(onClick={mediaPicker.launch(arrayOf("image/*","video/*"))},enabled=!busy,modifier=Modifier.fillMaxWidth()) {
                    Text(if(mediaUrl.isBlank()) "اختيار صورة أو فيديو من الهاتف" else "تغيير ملف الإعلان (" + mediaType + ")")
                }
                OutlinedTextField(destinationUrl,{destinationUrl=it},label={Text("رابط التواصل أو الموقع (اختياري)")},modifier=Modifier.fillMaxWidth(),singleLine=true)
                OutlinedTextField(contactPhone,{contactPhone=it},label={Text("رقم التواصل (اختياري)")},modifier=Modifier.fillMaxWidth(),singleLine=true)
                Box(Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick={targetProvinceExpanded=true},modifier=Modifier.fillMaxWidth()) {
                        Text("استهداف الإعلان: " + adProvinceLabel(targetProvince))
                    }
                    DropdownMenu(expanded=targetProvinceExpanded,onDismissRequest={targetProvinceExpanded=false}) {
                        iraqiAdProvinces.forEach { (code,label) -> DropdownMenuItem(text={Text(label)},onClick={targetProvince=code;targetProvinceExpanded=false}) }
                    }
                }
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    listOf(7,15,30).forEach { days -> FilterChip(selected=packageDays==days,onClick={packageDays=days},label={Text(days.toString()+" يوم")}) }
                }
                Text("السعر يحدد بالاتفاق مع الإدارة. لا تعمل الحملة قبل الموافقة وتسجيل الدفع.",color=Color(0xFFFFC66D),fontSize=10.sp)
                Button(enabled=!busy && title.length>=3 && mediaUrl.isNotBlank(),onClick={
                    scope.launch { busy=true; try {
                        advertiserResult {
                            val campaignRequestId = api.adCampaignIdempotencyKey(
                                title,description,mediaType,mediaUrl,destinationUrl,contactPhone,targetProvince,packageDays
                            )
                            api.createAdCampaign(
                                title,description,mediaType,mediaUrl,destinationUrl,contactPhone,targetProvince,packageDays,campaignRequestId
                            )
                            api.clearAdCampaignIdempotencyKey(
                                title,description,mediaType,mediaUrl,destinationUrl,contactPhone,targetProvince,packageDays,campaignRequestId
                            )
                            title=""; description=""; mediaUrl=""
                            message="أرسلت الحملة للمراجعة. لن تظهر قبل الموافقة وتأكيد الدفع."
                            refresh()
                        }.onFailure { message=it.message ?: "تعذر إنشاء الحملة." }
                    } finally { busy=false } }
                },modifier=Modifier.fillMaxWidth()) { Text("إرسال الحملة للمراجعة") }
            }
            Text("حملاتي الإعلانية",color=Color.White,fontWeight=FontWeight.Bold)
            val own = campaigns
            if(own==null || own.length()==0) Text("لا توجد حملات بعد.",color=Color.LightGray,fontSize=11.sp)
            else for(i in 0 until own.length()) {
                val row=own.optJSONObject(i) ?: JSONObject()
                val remaining=(row.optInt("price_iqd")-row.optInt("paid_iqd")).coerceAtLeast(0)
                Text(row.optString("title")+" • "+advertiserStatusLabel(row.optString("status"))+" • "+row.optInt("package_days")+" يوم\nمشاهدات: "+row.optLong("impressions")+" • نقرات: "+row.optLong("clicks")+"\nالسعر: "+row.optInt("price_iqd")+" • المدفوع: "+row.optLong("paid_iqd")+" • المتبقي: "+remaining+" د.ع",
                    color=Color.White,fontSize=11.sp,modifier=Modifier.fillMaxWidth().padding(vertical=5.dp)
                        .background(Color(0xFF17232E),RoundedCornerShape(15.dp))
                        .border(1.dp, Color(0xFF294553),RoundedCornerShape(15.dp)).padding(12.dp))
            }
        }

        if(isAdmin) {
            Divider(Modifier.padding(vertical=12.dp),color=Color.DarkGray)
            Text("إدارة المعلنين والإيرادات",color=Color(0xFFFF6B87),fontWeight=FontWeight.Bold)
            val totals=adminData?.optJSONObject("totals") ?: JSONObject()
            Text("المعلنون: "+totals.optLong("advertisers")+" • طلبات معلقة: "+totals.optLong("pendingAdvertisers"),color=Color.White,fontSize=11.sp)
            Text("حملات نشطة: "+totals.optLong("activeCampaigns")+" • بانتظار المراجعة: "+totals.optLong("pendingCampaigns"),color=Color.White,fontSize=11.sp)
            Text("مرات الظهور: "+totals.optLong("impressions")+" • النقرات: "+totals.optLong("clicks"),color=Color.White,fontSize=11.sp)
            Text("الإيراد المستلم: "+totals.optLong("receivedIqd")+" د.ع",color=Color(0xFF8BE0A2),fontWeight=FontWeight.Bold,fontSize=12.sp)
            Text("المبالغ المتبقية: "+totals.optLong("dueIqd")+" د.ع",color=Color(0xFFFFC66D),fontSize=12.sp)
            Text("مصاريف المنصة: "+totals.optLong("expensesIqd")+" د.ع",color=Color.LightGray,fontSize=12.sp)
            Text("صافي الربح المسجل: "+totals.optLong("netProfitIqd")+" د.ع",color=Color(0xFF8BE0A2),fontWeight=FontWeight.Bold,fontSize=13.sp)
            Text("طلبات اعتماد المعلنين",color=Color.White,fontWeight=FontWeight.Bold)
            val advertisers=adminData?.optJSONArray("advertisers")
            var pending=0
            if(advertisers!=null) for(i in 0 until advertisers.length()) {
                val row=advertisers.optJSONObject(i) ?: continue
                if(row.optString("status")!="pending") continue
                pending++
                Text(row.optString("business_name")+" • "+row.optString("category")+" • "+row.optString("province")+" • @"+row.optString("handle"),color=Color.White,fontSize=11.sp)
                Row {
                    TextButton(enabled=!busy,onClick={scope.launch { if(busy) return@launch; busy=true; try { api.reviewAdvertiser(row.optString("user_id"),"approved"); refresh(); message="تم اعتماد المعلن." } catch(error: CancellationException) { throw error } catch(error: Exception) { message=error.message ?: "تعذر اعتماد المعلن." } finally { busy=false } }}) { Text("اعتماد") }
                    TextButton(enabled=!busy,onClick={scope.launch { if(busy) return@launch; busy=true; try { api.reviewAdvertiser(row.optString("user_id"),"rejected","يرجى مراجعة بيانات النشاط"); refresh(); message="تم رفض الطلب." } catch(error: CancellationException) { throw error } catch(error: Exception) { message=error.message ?: "تعذر رفض الطلب." } finally { busy=false } }}) { Text("رفض") }
                }
            }
            if(pending==0) Text("لا توجد طلبات معلقة.",color=Color.LightGray,fontSize=10.sp)
            Text("الحملات والمبالغ",color=Color.White,fontWeight=FontWeight.Bold)
            val ads=adminData?.optJSONArray("campaigns")
            var shown=0
            if(ads!=null) for(i in 0 until ads.length()) {
                val row=ads.optJSONObject(i) ?: continue
                val state=row.optString("status")
                if(state!="pending_review" && state!="pending_payment" && !(state=="active" && row.optInt("paid_iqd")<row.optInt("price_iqd"))) continue
                shown++
                val id=row.optString("id")
                Text(row.optString("business_name")+" • "+row.optString("title")+" • "+advertiserStatusLabel(state)+" • "+row.optInt("package_days")+" يوم",color=Color.White,fontSize=11.sp)
                Text("السعر المتفق عليه: "+row.optInt("price_iqd")+" د.ع • المستلم: "+row.optInt("paid_iqd")+" د.ع",color=Color.LightGray,fontSize=10.sp)
                if(state=="pending_review") {
                    OutlinedTextField(campaignPrices[id].orEmpty(),{campaignPrices=campaignPrices+(id to it.filter(Char::isDigit))},label={Text("سعر الحملة بالدينار العراقي")},modifier=Modifier.fillMaxWidth(),singleLine=true)
                    Row {
                        TextButton(enabled=!busy && (campaignPrices[id]?.toIntOrNull() ?: 0)>0,onClick={scope.launch { if(busy) return@launch; busy=true; try { api.reviewAdCampaign(id,"approved",priceIqd=campaignPrices[id]!!.toInt()); campaignPrices=campaignPrices-id; refresh(); message="تم تحديد السعر والموافقة؛ الحملة تنتظر اكتمال الدفع." } catch(error: CancellationException) { throw error } catch(error: Exception) { message=error.message ?: "تعذر اعتماد الحملة." } finally { busy=false } }}) { Text("موافقة وتحديد السعر") }
                        TextButton(enabled=!busy,onClick={scope.launch { if(busy) return@launch; busy=true; try { api.reviewAdCampaign(id,"rejected","الإعلان لا يطابق شروط المنصة"); refresh(); message="تم رفض الحملة." } catch(error: CancellationException) { throw error } catch(error: Exception) { message=error.message ?: "تعذر رفض الحملة." } finally { busy=false } }}) { Text("رفض") }
                    }
                } else if(state=="pending_payment" || (state=="active" && row.optInt("paid_iqd")<row.optInt("price_iqd"))) {
                    OutlinedTextField(paymentAmounts[id].orEmpty(),{paymentAmounts=paymentAmounts+(id to it.filter(Char::isDigit))},label={Text("الدفعة المستلمة بالدينار")},modifier=Modifier.fillMaxWidth(),singleLine=true)
                    Box(Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick={paymentMethodExpanded=true},modifier=Modifier.fillMaxWidth()) {
                            Text("طريقة الدفع: " + when(paymentMethod) { "zain_cash" -> "زين كاش"; "superqi" -> "سوبر كي"; "bank_transfer" -> "تحويل مصرفي"; "other" -> "أخرى"; else -> "نقداً" })
                        }
                        DropdownMenu(expanded=paymentMethodExpanded,onDismissRequest={paymentMethodExpanded=false}) {
                            listOf("cash" to "نقداً","zain_cash" to "زين كاش","superqi" to "سوبر كي","bank_transfer" to "تحويل مصرفي","other" to "أخرى").forEach { (code,label) ->
                                DropdownMenuItem(text={Text(label)},onClick={paymentMethod=code;paymentMethodExpanded=false})
                            }
                        }
                    }
                    val amountNow=paymentAmounts[id]?.toIntOrNull() ?: 0
                    val remaining=(row.optInt("price_iqd")-row.optInt("paid_iqd")).coerceAtLeast(0)
                    Button(enabled=!busy && amountNow>0 && amountNow<=remaining,onClick={
                        scope.launch { if(busy) return@launch; busy=true; try {
                            // Reuse the same request key after an offline timeout or app restart.
                            val idempotencyKey = api.adPaymentIdempotencyKey(id,amountNow,paymentMethod)
                            val result=api.recordAdPayment(id,amountNow,paymentMethod,idempotencyKey)
                            api.clearAdPaymentIdempotencyKey(id,amountNow,paymentMethod,idempotencyKey)
                            paymentAmounts=paymentAmounts-id
                            val paymentMessage=if(result.optBoolean("duplicate")) "هذه الدفعة مسجلة مسبقاً؛ لم نكررها." else if(result.optString("status")=="active") "اكتمل الدفع وتفعّلت الحملة." else "تم تسجيل الدفعة. المتبقي "+result.optInt("remainingIqd")+" د.ع."
                            message=paymentMessage
                            try {
                                refresh()
                            } catch(refreshFailure: CancellationException) {
                                throw refreshFailure
                            } catch(refreshFailure: Exception) {
                                message=paymentMessage+" تعذر تحديث التقرير حالياً؛ الدفعة محفوظة، اضغط تحديث البيانات."
                            }
                        } catch(error: CancellationException) { throw error } catch(error: Exception) { message=error.message ?: "تعذر تسجيل الدفع." } finally { busy=false } }
                    }) { Text("تسجيل الدفعة") }
                }
            }
            if(shown==0) Text("لا توجد حملات تنتظر إجراءً إدارياً.",color=Color.LightGray,fontSize=10.sp)
            Divider(Modifier.padding(vertical=10.dp),color=Color.DarkGray)
            Text("تسجيل مصروف للمنصة",color=Color.White,fontWeight=FontWeight.Bold)
            OutlinedTextField(expenseAmount,{expenseAmount=it.filter(Char::isDigit)},label={Text("المبلغ بالدينار العراقي")},modifier=Modifier.fillMaxWidth(),singleLine=true)
            OutlinedTextField(expenseCategory,{expenseCategory=it},label={Text("نوع المصروف: استضافة، تسويق، صيانة...")},modifier=Modifier.fillMaxWidth(),singleLine=true)
            OutlinedTextField(expenseNote,{expenseNote=it},label={Text("ملاحظات (اختياري)")},modifier=Modifier.fillMaxWidth())
            Button(enabled=!busy && (expenseAmount.toIntOrNull() ?: 0)>0 && expenseCategory.trim().length>=2,onClick={scope.launch { if(busy) return@launch; busy=true; val amountNow=expenseAmount.toIntOrNull() ?: 0; val categoryNow=expenseCategory.trim(); val noteNow=expenseNote.trim(); try { val expenseKey=api.platformExpenseIdempotencyKey(amountNow,categoryNow,noteNow); api.recordPlatformExpense(amountNow,categoryNow,noteNow,expenseKey); api.clearPlatformExpenseIdempotencyKey(amountNow,categoryNow,noteNow,expenseKey); expenseAmount=""; expenseCategory=""; expenseNote=""; message="تم تسجيل المصروف."; refresh() } catch(error: CancellationException) { throw error } catch(error: Exception) { message=error.message ?: "تعذر تسجيل المصروف." } finally { busy=false } }},modifier=Modifier.fillMaxWidth()) { Text("حفظ المصروف") }
            Text("آخر المصاريف المسجلة",color=Color.White,fontWeight=FontWeight.Bold)
            val expenses=adminData?.optJSONArray("expenses")
            if(expenses==null || expenses.length()==0) Text("لا توجد مصاريف مسجلة.",color=Color.LightGray,fontSize=10.sp)
            else for(i in 0 until minOf(expenses.length(),10)) { val expense=expenses.optJSONObject(i) ?: continue; Text(expense.optString("category")+" • "+expense.optLong("amount_iqd")+" د.ع • "+expense.optString("note"),color=Color.LightGray,fontSize=10.sp) }
            TextButton(
            enabled = !refreshing && !busy,
            onClick = {
                scope.launch {
                    message = null
                    try {
                        refresh()
                        message = "تم تحديث بيانات المعلنين."
                    } catch (error: kotlinx.coroutines.CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        message = error.message ?: "تعذر تحديث بيانات المعلنين."
                    }
                }
            }
        ) {
            if (refreshing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(15.dp),
                    color = Color(0xFF36E8E3),
                    strokeWidth = 2.dp
                )
                Spacer(Modifier.width(7.dp))
            }
            Text(if (refreshing) "جارٍ تحديث البيانات..." else "تحديث بيانات المعلنين")
        }
        }
    }
}
