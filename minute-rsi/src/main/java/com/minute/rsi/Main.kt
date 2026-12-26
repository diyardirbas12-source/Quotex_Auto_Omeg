package com.minute.rsi
import android.app.Activity
import android.os.Bundle
import android.widget.*
import android.text.InputType
import org.json.JSONObject
import java.net.URL
import java.net.HttpURLConnection
import java.net.URLEncoder
import kotlin.math.*

class Main : Activity() {
 private lateinit var key: EditText
 private lateinit var symbol: EditText
 private lateinit var result: TextView
 private lateinit var go: Button
 private var generation = 0
 override fun onCreate(savedInstanceState: Bundle?) {
 super.onCreate(savedInstanceState)
 val root=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(24,40,24,24) }
 val scroll=ScrollView(this); scroll.addView(root); setContentView(scroll)
 fun label(s:String) { root.addView(TextView(this).apply { text=s; textSize=18f; setPadding(0,12,0,12) }) }
 label("Minute RSI | Quotex M1")
 label("OTCharts مصدر مستقل غير رسمي. لا تدخل كلمة مرور Quotex. المفتاح مؤقت ولا يُحفظ.")
 key=EditText(this).apply { hint="OTCharts API key"; inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD; isSaveEnabled=false }; root.addView(key)
 symbol=EditText(this).apply { hint="EURUSD_otc"; setText("EURUSD_otc"); isSingleLine=true }; root.addView(symbol)
 go=Button(this).apply { text="جلب الشموع وحساب RSI" }; root.addView(go)
 result=TextView(this).apply { textSize=17f; setPadding(0,16,0,0); text="بانتظار البيانات" }; root.addView(result)
 label("لقطة عند الطلب فقط، وليست بثًا حيًا. لا ينفذ صفقات. لا تستخدم القيم القديمة للدخول.")
 go.setOnClickListener {
 val k=key.text.toString().trim(); val s=symbol.text.toString().trim()
 if(k.isEmpty() || !s.matches(Regex("[A-Za-z0-9_#./-]+"))) { result.text="أدخل المفتاح ورمز الزوج"; return@setOnClickListener }
 go.isEnabled=false; result.text="جارٍ الجلب…"
 Thread {
 val message=try { load(k,s) } catch(e:Exception) { "فشل الجلب: " + (e.message ?: "خطأ اتصال") }
 runOnUiThread { if(!isFinishing && !isDestroyed) { result.text=message; go.isEnabled=true } }
 }.start()
 }
 }
 private fun load(k:String,s:String):String {
 val url=URL("https://otcharts.com/v1/candles?venue=quotex&symbol="+URLEncoder.encode(s,"UTF-8")+"&tf=60&limit=100")
 val c=url.openConnection() as HttpURLConnection
 c.connectTimeout=10000; c.readTimeout=10000; c.instanceFollowRedirects=false
 c.setRequestProperty("Authorization","Bearer $k")
 val j=try { val code=c.responseCode; require(code==200) { "HTTP $code؛ تحقق من المفتاح والخطة" }; JSONObject(c.inputStream.bufferedReader().use { it.readText() }) } finally { c.disconnect() }
 require((j.optJSONObject("gaps")?.optInt("missingBars",0) ?: 0)==0) { "فجوات في البيانات" }
 val a=j.getJSONArray("candles"); val now=System.currentTimeMillis()/1000
 val bars=(0 until a.length()).map { a.getJSONObject(it) }.filter { it.getLong("time")+60<=now }.sortedBy { it.getLong("time") }
 require(bars.size>=30) { "شموع غير كافية" }
 require(bars.zipWithNext().all { (a,b)-> b.getLong("time")-a.getLong("time")==60L }) { "شموع غير متصلة" }
 require(now-bars.last().getLong("time")-60<120) { "بيانات قديمة" }
 val v=bars.map { it.getDouble("close") }; require(v.all { it.isFinite() && it>0 })
 val r=rsi(v); val e9=ema(v,9); val e21=ema(v,21)
 val trend=if(e9>e21) "صاعد" else if(e9<e21) "هابط" else "عرضي"
 return "المصدر: OTCharts (غير رسمي)\nالزوج: $s\nRSI 14: %.2f\nEMA 9: %.6f\nEMA 21: %.6f\nالاتجاه: $trend\nالشموع المغلقة: ${v.size}\nآخر إغلاق: ${v.last()}\nوقت الإغلاق: ${java.util.Date((bars.last().getLong("time")+60)*1000)}\nحالة السوق: ${if(j.has("open") && !j.isNull("open")) j.getBoolean("open").toString() else "غير معروفة"}".format(java.util.Locale.US,r,e9,e21)
 }
 private fun rsi(v:List<Double>):Double {
 var g=0.0; var l=0.0
 for(i in 1..14) { val d=v[i]-v[i-1]; g+=max(d,0.0)/14; l+=max(-d,0.0)/14 }
 for(i in 15 until v.size) { val d=v[i]-v[i-1]; g=(13*g+max(d,0.0))/14; l=(13*l+max(-d,0.0))/14 }
 return if(g==0.0 && l==0.0) 50.0 else if(l==0.0) 100.0 else 100-100/(1+g/l)
 }
 private fun ema(v:List<Double>,n:Int):Double { var e=v.take(n).average(); val a=2.0/(n+1); for(i in n until v.size) e=a*v[i]+(1-a)*e; return e }
}
