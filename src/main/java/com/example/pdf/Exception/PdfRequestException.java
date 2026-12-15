package com.example.pdf.Exception;

public class PdfRequestException extends IllegalArgumentException {
    public PdfRequestException(String message) {
        super(message);
    }
}
