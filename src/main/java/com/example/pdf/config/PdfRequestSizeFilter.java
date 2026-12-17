package com.example.pdf.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

final class PdfRequestSizeFilter extends OncePerRequestFilter {
    private final long maxRequestBytes;

    PdfRequestSizeFilter(long maxRequestBytes) {
        this.maxRequestBytes = maxRequestBytes;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (maxRequestBytes >= 0 && "POST".equals(request.getMethod())
                && request.getRequestURI().startsWith(request.getContextPath() + "/api/pdf/")
                && request.getContentLengthLong() > maxRequestBytes) {
            response.setStatus(HttpStatus.CONTENT_TOO_LARGE.value());
            response.setContentType("text/plain");
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.getWriter().write("La carga supera el límite permitido.");
            response.flushBuffer();
            return;
        }
        chain.doFilter(request, response);
    }
}
