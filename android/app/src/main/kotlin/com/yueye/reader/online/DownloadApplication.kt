package com.yueye.reader.online

import android.app.Application
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import com.yueye.reader.data.BookStore
import kotlinx.coroutines.*

/** JobService 可在没有 Activity 的进程中恢复。 */
class ReaderApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        BookStore.init(this)
        Sites.init(this)
        Online.init(this)
        Downloads.init(this)
    }
}

internal class DownloadScheduler(private val context: Application) {
    private val scheduler = requireNotNull(context.getSystemService(JobScheduler::class.java))
    private val network = requireNotNull(context.getSystemService(ConnectivityManager::class.java))

    fun observe() {
        network.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(n: Network, caps: NetworkCapabilities) {
                Downloads.networkChanged()
            }

            override fun onLost(n: Network) {
                Downloads.networkChanged()
            }
        })
    }

    fun route(mobile: Boolean): Network? {
        val selected = network.activeNetwork ?: return null
        val caps = network.getNetworkCapabilities(selected) ?: return null
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return null
        return selected.takeIf { mobile || caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) }
    }

    fun connected(mobile: Boolean): Boolean = route(mobile) != null

    fun schedule(waiting: Boolean, mobile: Boolean): Boolean {
        // 立即任务也能离线完成缓存转存及公开副本。等待网络的任务另设约束，避免循环唤醒。
        val id = if (!waiting) 22000 else if (mobile) 22001 else 22002
        if (scheduler.getPendingJob(id) != null) return true
        val builder = JobInfo.Builder(id, ComponentName(context, DownloadService::class.java))
            .setPersisted(true)
        // 系统可满足网络约束时，默认网络仍可能是移动数据或 VPN，避免反复空唤醒。
        if (waiting) builder.setMinimumLatency(30_000)
        when {
            !waiting -> builder.setMinimumLatency(0)
            mobile -> builder.setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            Build.VERSION.SDK_INT >= 28 -> builder.setRequiredNetwork(
                NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
            )
            else -> builder.setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
        }
        return scheduler.schedule(builder.build()) == JobScheduler.RESULT_SUCCESS
    }
}

class DownloadService : JobService() {
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private val jobs = mutableMapOf<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        jobs[params.jobId] = scope.launch {
            val retry = try {
                withContext(Dispatchers.IO) { Downloads.drain() }
                false
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                true
            }
            jobs.remove(params.jobId)
            jobFinished(params, retry)
            if (!retry) Downloads.afterJob()
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        jobs.remove(params.jobId)?.cancel()
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
