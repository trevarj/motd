package io.github.trevarj.motd.ai.translation

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.text.BreakIterator
import java.util.Locale

private val literal = Regex("(?i)https?://[^\\s<>]+|irc[s]?://[^\\s<>]+|(?<![\\p{L}\\p{N}])[@#][\\p{L}\\p{N}_`^{}\\[\\]\\\\|~-]+|`[^`\\r\\n]+`|\\r\\n|[\\r\\n]")

internal suspend fun translateProse(
    text: String,
    source: String,
    translate: suspend (String) -> String,
): String {
    val sentences = BreakIterator.getSentenceInstance(Locale.forLanguageTag(source))

    suspend fun StringBuilder.sentence(
        start: Int,
        end: Int,
    ) {
        var first = start
        var last = end
        while (first < last && text[first].isWhitespace()) first++
        while (last > first && text[last - 1].isWhitespace()) last--
        if ((first until last).none { text[it].isLetter() }) {
            append(text, start, end)
        } else {
            currentCoroutineContext().ensureActive()
            append(text, start, first)
            append(translate(text.substring(first, last)).trim().also { check(it.isNotBlank()) })
            append(text, last, end)
        }
    }

    suspend fun StringBuilder.prose(
        start: Int,
        end: Int,
    ) {
        if (start == end) return
        sentences.setText(text.substring(start, end))
        var previous = sentences.first()
        var boundary = sentences.next()
        while (boundary != BreakIterator.DONE) {
            sentence(start + previous, start + boundary)
            previous = boundary
            boundary = sentences.next()
        }
    }

    return buildString(text.length) {
        var cursor = 0
        for (match in literal.findAll(text)) {
            prose(cursor, match.range.first)
            cursor = match.range.last + 1
            append(text, match.range.first, cursor)
        }
        prose(cursor, text.length)
    }
}

internal fun translationSample(
    source: String,
    length: TranslationSampleLength,
): String {
    val index = length.ordinal
    return when (source) {
        "en" -> {
            listOf(
                "I can't make it tomorrow. Can we move the test to Friday?",
                "The build passed, but the voice player still stops when I open another channel. I left two notes in #testing and asked @ana to check the logs after 17:30. Please keep the old build on the phone until we know the new one preserves the draft.",
                "I joined before lunch, caught up on the missing messages, and then tried to reproduce the bug on a slower connection. The app opened the right channel but showed yesterday's messages first. I waited until the new history arrived, held the microphone, and dictated a reply without closing the keyboard. The draft stayed in place when I switched back to the chat. I didn't send the reply because the translated preview omitted the time and changed who was supposed to upload the files. Please keep both test builds for tomorrow. The first is for comparing battery use, and the second is for checking whether the player still starts after a reconnect.",
            )[index]
        }

        "es" -> {
            listOf(
                "No puedo mañana. ¿Podemos hacer la prueba el viernes?",
                "La compilación pasó, pero el reproductor de voz se detiene cuando abro otro canal. Dejé dos notas en #testing y le pedí a @ana que mirara los registros después de las 17:30. No borres la versión anterior hasta saber si la nueva conserva el borrador.",
                "Entré antes de comer, leí los mensajes pendientes y luego intenté reproducir el fallo con una conexión más lenta. La aplicación abrió el canal correcto, pero primero mostró los mensajes de ayer. Esperé a que llegara el historial, mantuve pulsado el micrófono y dicté una respuesta sin cerrar el teclado. El borrador seguía allí cuando volví al chat. No lo envié porque la traducción había omitido la hora y cambiado quién tenía que subir los archivos. Guarda las dos versiones de prueba para mañana, por favor. La primera sirve para comparar el consumo de batería y la segunda para comprobar si el reproductor funciona tras volver a conectarse.",
            )[index]
        }

        "ar" -> {
            listOf(
                "لن أستطيع الحضور غدًا. هل يمكن أن ننقل الاختبار إلى يوم الجمعة؟",
                "نجح البناء، لكن مشغل الصوت يتوقف كلما فتحت قناة أخرى. تركت ملاحظتين في #testing وطلبت من @ana مراجعة السجلات بعد الساعة 17:30. من فضلك احتفظ بالنسخة السابقة على الهاتف حتى نتأكد من أن النسخة الجديدة تحفظ المسودة عند الانتقال بين المحادثات.",
                "دخلت قبل الغداء وقرأت الرسائل التي فاتتني ثم حاولت إعادة إنتاج المشكلة على اتصال أبطأ. فتح التطبيق القناة الصحيحة، لكنه عرض رسائل الأمس أولًا. انتظرت وصول السجل الجديد ثم ضغطت مطولًا على الميكروفون وأمليت ردًا دون إغلاق لوحة المفاتيح. بقيت المسودة كما هي عندما عدت إلى المحادثة. لم أرسل الرد لأن معاينة الترجمة أسقطت الوقت وغيّرت اسم الشخص الذي كان يفترض أن يرفع الملفات. من فضلك احتفظ بنسختي الاختبار حتى الغد. سنستخدم الأولى لمقارنة استهلاك البطارية والثانية للتأكد من أن تشغيل الصوت يبدأ بعد إعادة الاتصال. أرسل لي النتيجة بعد السادسة، ولا تحذف الملفات القديمة حتى نراجعها معًا ونستطيع إعادة الاختبار إذا ظهرت المشكلة مرة أخرى.",
            )[index]
        }

        "ja" -> {
            listOf(
                "明日は参加できません。テストを金曜日に変更できますか？",
                "ビルドは成功しましたが、別のチャンネルを開くと音声プレーヤーが止まります。#testing にメモを二つ残したので、17時30分以降にログを確認してください。下書きが保存されると分かるまで、以前のビルドは携帯に残しておいてください。",
                "昼食前にログインして未読のメッセージを確認し、回線を遅くして不具合を再現しようとしました。アプリは正しいチャンネルを開きましたが、最初に昨日のメッセージが表示されました。新しい履歴が届くのを待ち、キーボードを閉じずにマイクを長押しして返信を入力しました。チャットに戻っても下書きは残っていました。ただし、翻訳では時刻が抜けていて、誰がファイルをアップロードするのかも変わっていたので、返信は送信しませんでした。明日までテスト用のビルドを両方残しておいてください。一つは電池の消費を比較し、もう一つは再接続後もプレーヤーが起動することを確かめるために使います。",
            )[index]
        }

        else -> {
            error("No benchmark samples for this language")
        }
    }
}
