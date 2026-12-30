package io.github.trevarj.motd.ai.translation

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.languageid.LanguageIdentifier
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.trevarj.motd.R
import kotlinx.coroutines.tasks.await
import javax.inject.Inject

@Module
@InstallIn(SingletonComponent::class)
internal interface MlKitTranslationModule {
    @Binds
    fun googleTranslation(engine: MlKitTranslation): GoogleTranslation
}

internal class MlKitTranslation
    @Inject
    constructor() : GoogleTranslation {
        override val languages = TranslateLanguage.getAllLanguages().toSet()
        override val badge = TranslationBadge(R.drawable.powered_by_google_translate, R.drawable.powered_by_google_translate_dark)

        override suspend fun identify(text: String): String? =
            LanguageIdentification.getClient().use { identifier ->
                val tag = identifier.identifyLanguage(text).await()
                if (tag == LanguageIdentifier.UNDETERMINED_LANGUAGE_TAG) null else TranslateLanguage.fromLanguageTag(tag)
            }

        override suspend fun downloaded(): Set<String> =
            RemoteModelManager.getInstance().getDownloadedModels(TranslateRemoteModel::class.java).await().mapTo(mutableSetOf()) { it.language }

        override suspend fun download(language: String) {
            val conditions = DownloadConditions.Builder().requireWifi().build()
            RemoteModelManager.getInstance().download(model(language), conditions).await()
        }

        override suspend fun remove(language: String) {
            RemoteModelManager.getInstance().deleteDownloadedModel(model(language)).await()
        }

        private fun model(language: String) = TranslateRemoteModel.Builder(requireNotNull(TranslateLanguage.fromLanguageTag(language))).build()

        override suspend fun translate(
            direction: TranslationDirection,
            text: String,
        ): String {
            val options =
                TranslatorOptions.Builder()
                    .setSourceLanguage(requireNotNull(TranslateLanguage.fromLanguageTag(direction.source)))
                    .setTargetLanguage(requireNotNull(TranslateLanguage.fromLanguageTag(direction.target)))
                    .build()
            return Translation.getClient(options).use { translator ->
                translateProse(text, direction.source) { translator.translate(it).await() }
            }
        }
    }
