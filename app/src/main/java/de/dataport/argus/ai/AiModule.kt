package de.dataport.argus.ai

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class AiModule {
    @Binds
    @Singleton
    abstract fun bindBenchmarkRunner(service: LiteRtBenchmarkService): AiBenchmarkRunner

    @Binds
    @Singleton
    abstract fun bindAssistantRunner(service: LiteRtAssistantService): AiAssistantRunner
}
