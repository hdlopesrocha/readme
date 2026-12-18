package com.pdfreader.app.di

import android.util.Log
import com.pdfreader.app.work.WorkManagerScheduler
import com.pdfreader.core.common.model.ProcessingCoordinator
import com.pdfreader.core.common.port.AppLogger
import com.pdfreader.core.common.port.BackgroundWorkScheduler
import com.pdfreader.core.common.processing.PriorityProcessingCoordinator
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

class AndroidLogger : AppLogger {
    override fun d(tag: String, message: String) {
        Log.d("PdfReader/$tag", message)
    }

    override fun w(tag: String, message: String, throwable: Throwable?) {
        Log.w("PdfReader/$tag", message, throwable)
    }

    override fun e(tag: String, message: String, throwable: Throwable?) {
        Log.e("PdfReader/$tag", message, throwable)
    }
}

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    fun provideProcessingCoordinator(): ProcessingCoordinator = PriorityProcessingCoordinator()

    @Provides
    @Singleton
    fun provideAppLogger(): AppLogger = AndroidLogger()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class AppBindingsModule {
    @Binds
    @Singleton
    abstract fun bindBackgroundWorkScheduler(impl: WorkManagerScheduler): BackgroundWorkScheduler
}
