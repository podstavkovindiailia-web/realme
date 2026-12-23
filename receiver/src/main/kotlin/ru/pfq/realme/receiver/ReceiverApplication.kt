package ru.pfq.realme.receiver

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import java.nio.file.Path

/** Приложение-приёмник: принимает чанки с телефона, склеивает архив, проверяет SHA-256 и показывает «Готово». */
@SpringBootApplication
@ConfigurationPropertiesScan
class ReceiverApplication

fun main(args: Array<String>) {
    runApplication<ReceiverApplication>(*args)
}

@ConfigurationProperties("realme")
data class RealmeProperties(val dataDir: Path, val maxChunks: Int)

/** Ошибка, текст которой показываем пользователю. */
class ApiException(val status: HttpStatus, override val message: String) : RuntimeException(message)

data class ErrorResponse(val message: String)

@RestControllerAdvice
class ApiErrors {
    @ExceptionHandler
    fun handle(e: ApiException): ResponseEntity<ErrorResponse> =
        ResponseEntity.status(e.status).body(ErrorResponse(e.message))
}
