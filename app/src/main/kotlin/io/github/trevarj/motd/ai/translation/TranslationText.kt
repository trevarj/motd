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
): String =
    when (source) {
        "ar" -> {
            length.sampleFor(
                "لن أستطيع الحضور غدًا. هل يمكن أن ننقل الاختبار إلى يوم الجمعة؟",
                "نجح البناء، لكن مشغل الصوت يتوقف كلما فتحت قناة أخرى. تركت ملاحظتين في #testing وطلبت من @ana مراجعة السجلات بعد الساعة 17:30. من فضلك احتفظ بالنسخة السابقة على الهاتف حتى نتأكد من أن النسخة الجديدة تحفظ المسودة عند الانتقال بين المحادثات.",
                "دخلت قبل الغداء وقرأت الرسائل التي فاتتني ثم حاولت إعادة إنتاج المشكلة على اتصال أبطأ. فتح التطبيق القناة الصحيحة، لكنه عرض رسائل الأمس أولًا. انتظرت وصول السجل الجديد ثم ضغطت مطولًا على الميكروفون وأمليت ردًا دون إغلاق لوحة المفاتيح. بقيت المسودة كما هي عندما عدت إلى المحادثة. لم أرسل الرد لأن معاينة الترجمة أسقطت الوقت وغيّرت اسم الشخص الذي كان يفترض أن يرفع الملفات. من فضلك احتفظ بنسختي الاختبار حتى الغد. سنستخدم الأولى لمقارنة استهلاك البطارية والثانية للتأكد من أن تشغيل الصوت يبدأ بعد إعادة الاتصال. أرسل لي النتيجة بعد السادسة، ولا تحذف الملفات القديمة حتى نراجعها معًا ونستطيع إعادة الاختبار إذا ظهرت المشكلة مرة أخرى.",
            )
        }

        "bn" -> {
            length.sampleFor(
                "কাল আমি থাকতে পারব না। পরীক্ষাটা কি শুক্রবারে করা যায়?",
                "বিল্ড ঠিকঠাক হয়েছে, কিন্তু অন্য চ্যানেল খুললেই অডিও প্লেয়ার থেমে যাচ্ছে। #testing চ্যানেলে দুটো নোট রেখেছি, আর @ana যেন ১৭:৩০-এর পর লগগুলো দেখে, সেটাও বলে দিয়েছি। নতুন বিল্ডে খসড়া ঠিকমতো থাকে কি না, সেটা নিশ্চিত না হওয়া পর্যন্ত পুরোনোটা ফোনে রেখো।",
                "দুপুরের খাবারের আগে চ্যাটে ঢুকে যে বার্তাগুলো পড়া হয়নি সেগুলো দেখে নিলাম। তারপর ধীরগতির সংযোগে সমস্যাটা আবার ঘটানোর চেষ্টা করলাম। অ্যাপ ঠিক চ্যানেলটাই খুলল, কিন্তু প্রথমে গতকালের বার্তা দেখাল। নতুন বার্তাগুলো আসার পর কিবোর্ড বন্ধ না করেই মাইকের বোতাম চেপে ধরে মুখে বলে একটা উত্তর লিখলাম। চ্যাটে ফিরে দেখি খসড়াটা ঠিকই আছে। অনুবাদের প্রিভিউতে সময়টা বাদ পড়েছিল আর কে ফাইলগুলো আপলোড করবে সেটাও বদলে গিয়েছিল, তাই উত্তরটা পাঠাইনি। কাল পর্যন্ত পরীক্ষার দুটো বিল্ডই রেখো। প্রথমটা দিয়ে ব্যাটারির খরচ তুলনা করব, আর দ্বিতীয়টা দিয়ে দেখব সংযোগ ফিরে এলে প্লেয়ার আবার চালু হয় কি না।",
            )
        }

        "en" -> {
            length.sampleFor(
                "I can't make it tomorrow. Can we move the test to Friday?",
                "The build passed, but the voice player still stops when I open another channel. I left two notes in #testing and asked @ana to check the logs after 17:30. Please keep the old build on the phone until we know the new one preserves the draft.",
                "I joined before lunch, caught up on the missing messages, and then tried to reproduce the bug on a slower connection. The app opened the right channel but showed yesterday's messages first. I waited until the new history arrived, held the microphone, and dictated a reply without closing the keyboard. The draft stayed in place when I switched back to the chat. I didn't send the reply because the translated preview omitted the time and changed who was supposed to upload the files. Please keep both test builds for tomorrow. The first is for comparing battery use, and the second is for checking whether the player still starts after a reconnect.",
            )
        }

        "es" -> {
            length.sampleFor(
                "No puedo mañana. ¿Podemos hacer la prueba el viernes?",
                "La compilación pasó, pero el reproductor de voz se detiene cuando abro otro canal. Dejé dos notas en #testing y le pedí a @ana que mirara los registros después de las 17:30. No borres la versión anterior hasta saber si la nueva conserva el borrador.",
                "Entré antes de comer, leí los mensajes pendientes y luego intenté reproducir el fallo con una conexión más lenta. La aplicación abrió el canal correcto, pero primero mostró los mensajes de ayer. Esperé a que llegara el historial, mantuve pulsado el micrófono y dicté una respuesta sin cerrar el teclado. El borrador seguía allí cuando volví al chat. No lo envié porque la traducción había omitido la hora y cambiado quién tenía que subir los archivos. Guarda las dos versiones de prueba para mañana, por favor. La primera sirve para comparar el consumo de batería y la segunda para comprobar si el reproductor funciona tras volver a conectarse.",
            )
        }

        "fr" -> {
            length.sampleFor(
                "Je ne pourrai pas être là demain. On peut reporter le test à vendredi ?",
                "La compilation a réussi, mais la lecture audio s'interrompt toujours quand j'ouvre un autre canal. J'ai laissé deux notes dans #testing et demandé à @ana de regarder les logs après 17 h 30. Garde l'ancienne version sur le téléphone tant qu'on n'est pas sûrs que la nouvelle conserve le brouillon.",
                "Je me suis connecté avant le déjeuner, j'ai lu les messages que j'avais manqués, puis j'ai essayé de reproduire le bug avec une connexion plus lente. L'appli a ouvert le bon canal, mais elle a d'abord affiché les messages d'hier. J'ai attendu que les messages récents se chargent, puis j'ai maintenu le bouton du micro enfoncé pour dicter une réponse sans fermer le clavier. Le brouillon était toujours là quand je suis revenu dans le chat. Je n'ai pas envoyé ma réponse : dans l'aperçu de la traduction, l'heure avait disparu et ce n'était plus la bonne personne qui devait envoyer les fichiers. Garde les deux versions de test pour demain, s'il te plaît. La première servira à comparer la consommation de batterie, la seconde à vérifier que la lecture redémarre après une reconnexion.",
            )
        }

        "hi" -> {
            length.sampleFor(
                "कल मैं नहीं आ पाऊँगा। क्या हम टेस्ट शुक्रवार को कर सकते हैं?",
                "बिल्ड बन गया, लेकिन जैसे ही मैं कोई दूसरा चैनल खोलता हूँ, ऑडियो प्लेयर अब भी रुक जाता है। मैंने #testing में दो नोट छोड़े हैं और @ana से कहा है कि शाम साढ़े पाँच बजे के बाद लॉग देख ले। जब तक यह पता न चल जाए कि नए बिल्ड में ड्राफ़्ट बचा रहता है, पुराना बिल्ड फ़ोन में ही रखना।",
                "मैंने दोपहर के खाने से पहले चैट खोली, छूटे हुए संदेश पढ़े और फिर धीमे कनेक्शन पर वही गड़बड़ी दोहराने की कोशिश की। ऐप ने सही चैनल खोला, लेकिन पहले कल के संदेश दिखाए। नए संदेश लोड होने पर मैंने कीबोर्ड बंद किए बिना माइक का बटन दबाए रखा और बोलकर जवाब लिखा। चैट में लौटने पर ड्राफ़्ट वहीं था। मैंने जवाब नहीं भेजा, क्योंकि अनुवाद के प्रीव्यू में समय गायब था और फ़ाइलें अपलोड करने की ज़िम्मेदारी किसी और को दे दी गई थी। कल के लिए टेस्ट वाले दोनों बिल्ड रख लेना। पहले से बैटरी की खपत की तुलना करेंगे और दूसरे से देखेंगे कि कनेक्शन दोबारा जुड़ने के बाद प्लेयर चलता है या नहीं।",
            )
        }

        "id" -> {
            length.sampleFor(
                "Besok aku nggak bisa ikut. Bisa geser tesnya ke hari Jumat?",
                "Build-nya berhasil, tapi pemutar audio masih berhenti setiap kali aku buka kanal lain. Aku sudah meninggalkan dua catatan di #testing dan minta @ana mengecek log setelah pukul 17.30. Jangan hapus versi lama dari ponsel sampai kita yakin drafnya tetap tersimpan di versi baru.",
                "Aku masuk sebelum makan siang, baca pesan yang terlewat, lalu coba memunculkan lagi bug itu dengan koneksi yang lebih lambat. Aplikasi membuka kanal yang benar, tapi malah menampilkan pesan kemarin dulu. Setelah pesan terbaru muncul, aku menahan tombol mikrofon dan mendiktekan balasan tanpa menutup papan ketik. Waktu aku kembali ke obrolan, drafnya masih ada. Balasannya tidak jadi kukirim karena di pratinjau terjemahan jamnya hilang dan orang yang seharusnya mengunggah berkas malah berubah. Tolong simpan kedua build uji coba itu sampai besok. Yang pertama buat membandingkan pemakaian baterai, yang kedua buat memastikan pemutar masih bisa jalan setelah koneksi tersambung lagi.",
            )
        }

        "ja" -> {
            length.sampleFor(
                "明日は参加できません。テストを金曜日に変更できますか？",
                "ビルドは成功しましたが、別のチャンネルを開くと音声プレーヤーが止まります。#testing にメモを二つ残したので、17時30分以降にログを確認してください。下書きが保存されると分かるまで、以前のビルドは携帯に残しておいてください。",
                "昼食前にログインして未読のメッセージを確認し、回線を遅くして不具合を再現しようとしました。アプリは正しいチャンネルを開きましたが、最初に昨日のメッセージが表示されました。新しい履歴が届くのを待ち、キーボードを閉じずにマイクを長押しして返信を入力しました。チャットに戻っても下書きは残っていました。ただし、翻訳では時刻が抜けていて、誰がファイルをアップロードするのかも変わっていたので、返信は送信しませんでした。明日までテスト用のビルドを両方残しておいてください。一つは電池の消費を比較し、もう一つは再接続後もプレーヤーが起動することを確かめるために使います。",
            )
        }

        "pt" -> {
            length.sampleFor(
                "Amanhã não vou conseguir participar. Dá pra passar o teste pra sexta?",
                "A compilação deu certo, mas o player de áudio ainda para quando abro outro canal. Deixei duas anotações no #testing e pedi pra @ana conferir os logs depois das 17h30. Mantém a versão antiga no celular até a gente ter certeza de que a nova não perde o rascunho.",
                "Entrei antes do almoço, li as mensagens que tinha perdido e tentei reproduzir o problema com uma conexão mais lenta. O app abriu o canal certo, mas mostrou primeiro as mensagens de ontem. Esperei as mensagens novas chegarem, segurei o botão do microfone e ditei uma resposta sem fechar o teclado. Quando voltei pro chat, o rascunho ainda estava lá. Não mandei a resposta porque na prévia da tradução o horário tinha sumido e a pessoa que precisava enviar os arquivos já não era a mesma. Guarda as duas versões de teste pra amanhã, por favor. A primeira é pra comparar o consumo de bateria, e a segunda é pra ver se o player volta a funcionar depois de reconectar.",
            )
        }

        "ru" -> {
            length.sampleFor(
                "Завтра у меня не получится. Можем перенести тест на пятницу?",
                "Сборка прошла, но при переходе в другой канал аудиоплеер всё ещё останавливается. Я оставил две заметки в #testing и попросил @ana посмотреть логи после 17:30. Пока не убедимся, что в новой версии черновик не пропадает, оставь старую на телефоне.",
                "До обеда я зашёл в чат, прочитал пропущенные сообщения и попробовал воспроизвести ошибку на медленном соединении. Приложение открыло нужный канал, но сначала показало вчерашние сообщения. Я дождался, пока загрузятся новые, зажал кнопку микрофона и надиктовал ответ, не закрывая клавиатуру. Когда я вернулся в чат, черновик был на месте. Отправлять ответ не стал: в предварительном переводе пропало время, а загрузить файлы должен был уже кто-то другой. Пожалуйста, оставь обе тестовые сборки на завтра. На первой сравним расход батареи, а на второй проверим, запускается ли плеер после переподключения.",
            )
        }

        "ur" -> {
            length.sampleFor(
                "میں کل نہیں آ سکوں گا۔ کیا ٹیسٹ جمعے کو کر سکتے ہیں؟",
                "بلڈ تو کامیاب رہی، لیکن دوسرا چینل کھولتے ہی آڈیو پلیئر اب بھی رک جاتا ہے۔ میں نے #testing میں دو نوٹ چھوڑے ہیں اور @ana سے کہا ہے کہ شام ساڑھے پانچ بجے کے بعد لاگز دیکھ لے۔ جب تک یقین نہ ہو جائے کہ نئی بلڈ میں مسودہ محفوظ رہتا ہے، پرانی بلڈ فون پر ہی رکھنا۔",
                "دوپہر کے کھانے سے پہلے میں چیٹ میں آیا، رہ جانے والے پیغامات پڑھے، پھر سست کنکشن پر وہی خرابی دوبارہ پیدا کرنے کی کوشش کی۔ ایپ نے صحیح چینل تو کھولا، مگر پہلے کل کے پیغامات دکھائے۔ نئے پیغامات آنے کے بعد میں نے کی بورڈ بند کیے بغیر مائیک کا بٹن دبا کر جواب بول کر لکھوایا۔ واپس چیٹ میں آیا تو مسودہ وہیں تھا۔ میں نے جواب نہیں بھیجا، کیونکہ ترجمے کے پیش منظر میں وقت غائب تھا اور فائلیں اپ لوڈ کرنے والے کا نام بھی بدل گیا تھا۔ دونوں ٹیسٹ بلڈز کل تک رکھ لینا۔ پہلی سے بیٹری کے استعمال کا موازنہ کریں گے اور دوسری سے دیکھیں گے کہ دوبارہ کنکشن بننے پر پلیئر چلتا ہے یا نہیں۔",
            )
        }

        "zh-Hans" -> {
            length.sampleFor(
                "我明天来不了。测试能改到周五吗？",
                "这次构建成功了，但我一切到别的频道，音频就停了。我在 #testing 留了两条备注，也请 @ana 在 17:30 以后看一下日志。先别删手机里的旧版本，等确认新版能保住草稿再说。",
                "午饭前我进了聊天室，补看了漏掉的消息，然后用慢一点的网络试着复现那个问题。应用打开了正确的频道，但先显示的是昨天的消息。等新消息加载出来后，我没收起键盘，直接按住麦克风按钮，口述了一条回复。切回聊天时，草稿还在。我没把回复发出去，因为翻译预览漏了时间，还把该上传文件的人弄错了。麻烦把两个测试版本都留到明天。第一个用来比较耗电量，第二个用来确认重新连接后播放器还能不能启动。",
            )
        }

        "zh-Hant" -> {
            length.sampleFor(
                "我明天沒辦法參加。測試可以改到星期五嗎？",
                "這次順利編譯了，但我一切換到別的頻道，音訊播放還是會中斷。我在 #testing 留了兩則備註，也請 @ana 在 17:30 之後看一下記錄。先把舊版留在手機裡，等確定新版不會弄丟草稿再刪。",
                "午餐前我進了聊天室，把錯過的訊息看完，再用比較慢的網路試著重現那個問題。應用程式開對了頻道，卻先顯示昨天的訊息。我等新訊息載入後，沒有收起鍵盤，直接按住麥克風按鈕，用語音輸入一則回覆。切回聊天時，草稿還在。我沒送出回覆，因為翻譯預覽漏掉了時間，連要上傳檔案的人也寫錯了。麻煩把兩個測試版本都留到明天。第一個用來比較耗電量，第二個用來確認重新連線後播放器還能不能啟動。",
            )
        }

        else -> {
            error("No benchmark samples for $source")
        }
    }

private fun TranslationSampleLength.sampleFor(
    short: String,
    medium: String,
    long: String,
): String =
    when (this) {
        TranslationSampleLength.SHORT -> short
        TranslationSampleLength.MEDIUM -> medium
        TranslationSampleLength.LONG -> long
    }
