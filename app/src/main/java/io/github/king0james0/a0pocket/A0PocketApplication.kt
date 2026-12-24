package io.github.king0james0.a0pocket

import android.app.Application
import android.content.Context
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import android.net.ConnectivityManager
import android.net.Network
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.demo.DemoServer
import io.github.king0james0.a0pocket.inbox.Chime
import io.github.king0james0.a0pocket.lite.ChatGpt
import io.github.king0james0.a0pocket.ui.lock.AppLock
import io.github.king0james0.a0pocket.lite.LiteBackend
import io.github.king0james0.a0pocket.lite.LiteLink
import io.github.king0james0.a0pocket.lite.LiteModel
import io.github.king0james0.a0pocket.notices.Notices
import io.github.king0james0.a0pocket.notices.TaskWatch
import io.github.king0james0.a0pocket.pairing.ServerStore
import io.github.king0james0.a0pocket.live.Live
import io.github.king0james0.a0pocket.util.LogCollector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.Security

class A0PocketApplication : Application(), ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        LogCollector.init(this)
        ConfigManager.init(this)
        LiteModel.init(this)                         // L5: the model A0 Lite uses, in both processes
        ChatGpt.init(this)                           // L6: a ChatGPT plan sign-in, in both processes
        if (":a0lite" in getProcessName()) return    // A0 Lite's own processes (A0LiteService) run Python only
        LiteLink.init(this)
        LiteBackend.init(this)
        TaskWatch.init(this)
        installBouncyCastle()
        ServerStore.init(this)                       // A3: the kept server, before the first screen asks isConfigured()
        // Option C (A2): a live line only while the app is on screen. ProcessLifecycleOwner's ON_STOP
        // comes when the last activity leaves; the line drops 5 s after it.
        AppLock.init()                               // L7: a cold start asks when "Lock the app" is on
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { AppLock.onForeground(); Live.line.onForeground(); LiteLink.onForeground() }
            override fun onStop(owner: LifecycleOwner) { AppLock.onBackground(); Live.line.onBackground(); LiteLink.onBackground() }
        })
        (getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = Live.line.onNetworkAvailable()
            })

        // B4: a new what-is-new item while the app is open plays the phone's notification sound (Settings switch).
        CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
            Live.inbox.rings.collect {
                if (!Notices.onScreen(this@A0PocketApplication)) return@collect        // N1 keeps the line then; N3 has its own notice
                if (ConfigManager.newItemSound) Chime.play(this@A0PocketApplication)
                else LogCollector.i("Chime", "new item: sound is off in Settings")
            }
        }

        // N3: a result that came while the app is on the screen needs no notice
        CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
            Live.inbox.items.collect { if (!ConfigManager.demoMode && Notices.onScreen(this@A0PocketApplication)) TaskWatch.seen(it) }
        }

        // Demo mode (A10): the paired server is the in-app demo. No download: the demo needs no network.
        if (ConfigManager.demoMode) DemoServer.attach()
    }

    /**
     * Coil's singleton loader. VideoFrameDecoder lets AsyncImage render a
     * frame from a video file/URI as the thumbnail.
     */
    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .components { add(VideoFrameDecoder.Factory()) }
            .build()

    /**
     * Replace Android's stripped BouncyCastle stub (registered as "BC")
     * with the full bcprov-jdk18on we bundle. sshj requests X25519,
     * curve25519 KEX, and other primitives explicitly from provider "BC";
     * Android's stub doesn't have them, so without this the first
     * key-exchange attempt fails with "No such algorithm: X25519 for
     * provider BC". Removing the stub first and inserting the full BC
     * at position 1 makes sshj find the algorithms it needs.
     */
    private fun installBouncyCastle() {
        try {
            // Remove Android's stripped BC stub (if present) and add the
            // full bcprov-jdk18on at the END of the provider list. Order
            // matters here:
            //
            //   - sshj explicitly requests `Provider.getInstance(alg, "BC")`
            //     for curve25519 KEX + X25519 — that lookup is by provider
            //     NAME, so our BC wins regardless of position.
            //   - Android Keystore operations on Keystore-backed keys
            //     (like Ed25519 Signature.initSign) need to resolve through
            //     Android's default providers (AndroidKeyStore +
            //     AndroidKeyStoreBCWorkaround + Conscrypt). If we put BC at
            //     position 1, those operations hit BC first and error out
            //     with "Unsupported Android Keystore public key algorithm:
            //     ed25519" because BC can't work with opaque Keystore keys.
            //
            // Adding BC last gives us both behaviors.
            Security.removeProvider("BC")
            Security.addProvider(BouncyCastleProvider())
        } catch (t: Throwable) {
            LogCollector.w("BouncyCastle", "install failed: ${t.message}")
        }
    }
}
