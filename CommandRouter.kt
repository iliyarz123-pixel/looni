package com.looni.assistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.Settings
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** دستورهای صوتی را به کارهای واقعی گوشی تبدیل می‌کند. هر چیزی که شناخته نشود به AiBrain می‌رود. */
class CommandRouter(private val ctx: Context, private val brain: AiBrain) {

    private var torchOn = false

    private val appAliases = mapOf(
        "واتس اپ" to "whatsapp", "واتساپ" to "whatsapp", "تلگرام" to "telegram",
        "اینستاگرام" to "instagram", "کروم" to "chrome", "یوتیوب" to "youtube",
        "دوربین" to "camera", "نقشه" to "maps", "گالری" to "photos",
        "تنظیمات" to "settings", "ماشین حساب" to "calculator", "مخاطبین" to "contacts"
    )

    suspend fun handle(raw: String): String {
        val t = normalize(raw)
        return when {
            // ساعت و تاریخ
            t.contains("ساعت چند") ->
                "ساعت " + SimpleDateFormat("HH:mm", Locale.US).format(Date()) + " است."

            // تماس
            Regex("""(?:زنگ بزن به|زنگ بزن|تماس بگیر با|تماس با|شماره بگیر)\s+(.+)""").find(t) != null -> {
                val name = Regex("""(?:زنگ بزن به|زنگ بزن|تماس بگیر با|تماس با|شماره بگیر)\s+(.+)""").find(t)!!.groupValues[1].trim()
                call(name)
            }

            // پیامک
            Regex("""(?:پیامک|اس ام اس|پیام)\s+(?:بده\s+)?(?:به\s+)?(.+?)\s+(?:بگو|بنویس|که)\s+(.+)""").find(t) != null -> {
                val m = Regex("""(?:پیامک|اس ام اس|پیام)\s+(?:بده\s+)?(?:به\s+)?(.+?)\s+(?:بگو|بنویس|که)\s+(.+)""").find(t)!!
                sms(m.groupValues[1].trim(), m.groupValues[2].trim())
            }

            // تایمر
            Regex("""تایمر.*?(\d+)\s*(ثانیه|دقیقه|ساعت)""").find(t) != null -> {
                val m = Regex("""تایمر.*?(\d+)\s*(ثانیه|دقیقه|ساعت)""").find(t)!!
                timer(m.groupValues[1].toInt(), m.groupValues[2])
            }

            // آلارم
            Regex("""(?:آلارم|الارم|هشدار|بیدارم کن).*?(\d{1,2})(?::(\d{2}))?""").find(t) != null -> {
                val m = Regex("""(?:آلارم|الارم|هشدار|بیدارم کن).*?(\d{1,2})(?::(\d{2}))?""").find(t)!!
                var h = m.groupValues[1].toInt()
                val min = m.groupValues[2].ifEmpty { "0" }.toInt()
                val pm = listOf("عصر", "شب", "بعدازظهر", "بعد از ظهر").any { t.contains(it) }
                if (pm && h < 12) h += 12
                alarm(h, min)
            }

            // چراغ قوه
            t.contains("چراغ قوه") -> torch(!t.contains("خاموش"))

            // صدا
            t.contains("صدا") && (t.contains("زیاد") || t.contains("بالا")) -> volume(true)
            t.contains("صدا") && (t.contains("کم") || t.contains("پایین")) -> volume(false)

            // تنظیمات
            t.contains("وای فای") || t.contains("اینترنت را") -> {
                launch(Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)); "پنل اینترنت باز شد."
            }
            t.contains("بلوتوث") -> {
                launch(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); "تنظیمات بلوتوث باز شد."
            }

            // جستجو
            Regex("""(?:جستجو کن|سرچ کن)\s+(.+)""").find(t) != null -> {
                val q = Regex("""(?:جستجو کن|سرچ کن)\s+(.+)""").find(t)!!.groupValues[1]
                launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(q))))
                "دارم دنبال $q می‌گردم."
            }

            // باز کردن برنامه
            Regex("""(?:باز کن|اجرا کن|بازکن)\s+(.+)""").find(t) != null ->
                openApp(Regex("""(?:باز کن|اجرا کن|بازکن)\s+(.+)""").find(t)!!.groupValues[1].trim())
            Regex("""(.+?)\s+(?:را|رو)?\s*(?:باز کن|اجرا کن)""").find(t) != null ->
                openApp(Regex("""(.+?)\s+(?:را|رو)?\s*(?:باز کن|اجرا کن)""").find(t)!!.groupValues[1].trim())

            // هر چیز دیگر → هوش مصنوعی
            else -> brain.ask(raw)
        }
    }

    // ---------- کارها ----------

    private fun has(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

    private fun launch(i: Intent) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
    }

    private fun findNumber(name: String): String? {
        if (!has(Manifest.permission.READ_CONTACTS)) return null
        val c = ctx.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " LIKE ?",
            arrayOf("%$name%"), null
        )
        c.use { if (it != null && it.moveToFirst()) return it.getString(0) }
        return null
    }

    private fun call(name: String): String {
        if (!has(Manifest.permission.CALL_PHONE)) return "اجازه تماس داده نشده."
        val number = findNumber(name) ?: return "مخاطبی به اسم $name پیدا نکردم."
        launch(Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(number))))
        return "دارم به $name زنگ می‌زنم."
    }

    @Suppress("DEPRECATION")
    private fun sms(name: String, text: String): String {
        if (!has(Manifest.permission.SEND_SMS)) return "اجازه ارسال پیامک داده نشده."
        val number = findNumber(name) ?: return "مخاطبی به اسم $name پیدا نکردم."
        val sm = SmsManager.getDefault()
        sm.sendMultipartTextMessage(number, null, sm.divideMessage(text), null, null)
        return "پیامک برای $name فرستاده شد."
    }

    private fun alarm(h: Int, m: Int): String {
        launch(Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, h)
            putExtra(AlarmClock.EXTRA_MINUTES, m)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        })
        return "آلارم روی ساعت %02d:%02d تنظیم شد.".format(h, m)
    }

    private fun timer(n: Int, unit: String): String {
        val sec = when (unit) { "ساعت" -> n * 3600; "دقیقه" -> n * 60; else -> n }
        launch(Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, sec)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        })
        return "تایمر $n $unit شروع شد."
    }

    private fun torch(on: Boolean): String {
        return try {
            val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = cm.cameraIdList.first {
                cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            cm.setTorchMode(id, on)
            torchOn = on
            if (on) "چراغ قوه روشن شد." else "چراغ قوه خاموش شد."
        } catch (e: Exception) {
            "چراغ قوه در دسترس نیست."
        }
    }

    private fun volume(up: Boolean): String {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        repeat(3) {
            am.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
                AudioManager.FLAG_SHOW_UI
            )
        }
        return if (up) "صدا بالا رفت." else "صدا کم شد."
    }

    private fun openApp(name: String): String {
        val key = (appAliases[name] ?: name).lowercase()
        val pm = ctx.packageManager
        val apps = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
        )
        val hit = apps.firstOrNull { it.loadLabel(pm).toString().lowercase().contains(key) }
            ?: return "برنامه‌ای به اسم $name پیدا نکردم."
        val i = pm.getLaunchIntentForPackage(hit.activityInfo.packageName)
            ?: return "نتونستم $name را باز کنم."
        launch(i)
        return "$name باز شد."
    }

    private fun normalize(s: String): String {
        val sb = StringBuilder()
        for (c in s.trim()) sb.append(
            when (c) {
                'ي' -> 'ی'
                'ك' -> 'ک'
                in '۰'..'۹' -> '0' + (c - '۰')
                in '٠'..'٩' -> '0' + (c - '٠')
                '\u200c' -> ' '
                else -> c
            }
        )
        return sb.toString().lowercase()
    }
}
