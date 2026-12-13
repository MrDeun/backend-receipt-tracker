package org.example

import io.ktor.server.application.Application
import io.ktor.server.application.log
import org.example.config.AppConfig
import org.example.plugins.configureApiKey
import org.example.plugins.configureMonitoring
import org.example.plugins.configureSerialization
import org.example.plugins.configureStatusPages
import org.example.routing.AppDependencies
import org.example.routing.configureRouting

fun Application.module(config: AppConfig = AppConfig.fromEnv()) {
    val dependencies = AppDependencies.create(config)

    configureSerialization()
    configureMonitoring()
    configureStatusPages()
    configureApiKey(config.apiKey)
    configureRouting(dependencies)

    log.info(
        "Receipt tracker ready (dataDir={}, ocrEnabled={}, ocrEngine={})",
        config.dataDir.toAbsolutePath(),
        dependencies.ocr.enabled,
        dependencies.ocr.engineName,
    )
}
