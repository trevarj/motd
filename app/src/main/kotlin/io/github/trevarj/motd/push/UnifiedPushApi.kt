package io.github.trevarj.motd.push

import android.content.Context
import android.content.pm.PackageManager
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.trevarj.motd.BuildConfig
import org.unifiedpush.android.connector.UnifiedPush
import javax.inject.Inject
import javax.inject.Singleton

interface UnifiedPushApi {
    val embeddedDistributor: String?

    fun getDistributors(): List<String>

    fun getSavedDistributor(): String?

    fun saveDistributor(distributor: String)

    fun removeDistributor()

    fun registerApp(
        instance: String,
        vapid: String? = null,
    )

    fun unregisterApp(instance: String)
}

@Singleton
class UnifiedPushApiImpl
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : UnifiedPushApi {
        override val embeddedDistributor = if (BuildConfig.MOTD_PLAY) context.packageName else null

        override fun getDistributors(): List<String> {
            val installed = UnifiedPush.getDistributors(context)
            return if (BuildConfig.MOTD_PLAY && context.packageName in installed && !available(context.packageName)) {
                installed - context.packageName
            } else {
                installed
            }
        }

        override fun getSavedDistributor(): String? = UnifiedPush.getSavedDistributor(context)?.takeIf(::available)

        private fun available(distributor: String): Boolean {
            if (!BuildConfig.MOTD_PLAY || distributor != embeddedDistributor) return true
            return try {
                context.packageManager.getApplicationInfo("com.google.android.gms", 0).enabled
            } catch (_: PackageManager.NameNotFoundException) {
                false
            }
        }

        override fun saveDistributor(distributor: String) = UnifiedPush.saveDistributor(context, distributor)

        override fun removeDistributor() = UnifiedPush.removeDistributor(context)

        override fun registerApp(
            instance: String,
            vapid: String?,
        ) = UnifiedPush.register(context, instance = instance, vapid = vapid)

        override fun unregisterApp(instance: String) = UnifiedPush.unregister(context, instance)
    }
