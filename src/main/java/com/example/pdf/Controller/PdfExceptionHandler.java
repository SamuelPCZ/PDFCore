package com.example.pdf.Controller;

import com.example.pdf.Exception.InvalidPdfException;
import com.example.pdf.Exception.PdfRequestException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;

import java.nio.charset.StandardCharsets;

@RestControllerAdvice
public class PdfExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(PdfExceptionHandler.class);
    private static final MediaType PLAIN_UTF8 = new MediaType(MediaType.TEXT_PLAIN, StandardCharsets.UTF_8);

    @ExceptionHandler(PdfRequestException.class)
    ResponseEntity<String> invalidInput(PdfRequestException exception) {
        return ResponseEntity.badRequest().contentType(PLAIN_UTF8).body(exception.getMessage());
    }

    @ExceptionHandler(InvalidPdfException.class)
    ResponseEntity<String> invalidPdf() {
        return ResponseEntity.badRequest().contentType(PLAIN_UTF8)
                .body("No se pudo procesar el documento. Comprueba que sea un PDF válido y que pueda abrirse sin contraseña.");
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<String> uploadTooLarge() {
        return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).contentType(PLAIN_UTF8)
                .body("La carga supera el límite permitido.");
    }

    @ExceptionHandler(MultipartException.class)
    ResponseEntity<String> invalidUpload() {
        return ResponseEntity.badRequest().contentType(PLAIN_UTF8)
                .body("No se pudo leer la carga de archivos.");
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<String> unexpectedError(Exception exception) {
        if (exception instanceof ErrorResponse error && error.getStatusCode().is4xxClientError()) {
            return ResponseEntity.status(error.getStatusCode()).headers(error.getHeaders())
                    .contentType(PLAIN_UTF8).body("La solicitud no es válida para esta operación.");
        }
        log.error("Error interno al procesar una solicitud", exception);
        return ResponseEntity.internalServerError().contentType(PLAIN_UTF8)
                .body("Ocurrió un error interno al procesar la solicitud.");
    }
}
