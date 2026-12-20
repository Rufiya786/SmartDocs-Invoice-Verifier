package com.rufiya.invoiceverifier.service;

import com.rufiya.invoiceverifier.exception.InvalidFileException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Service;

import java.io.IOException;

@Service
public class PdfProcessingService {

    // Reads the text inside a text-based PDF. Scanned PDFs usually return empty text.
    public String extractText(byte[] pdfBytes) {
        try (PDDocument document = Loader.loadPDF(pdfBytes)) {
            if (document.getNumberOfPages() == 0) {
                throw new InvalidFileException("The PDF has no pages.");
            }
            return new PDFTextStripper().getText(document);
        } catch (IOException e) {
            throw new InvalidFileException("The PDF is corrupted or cannot be read.");
        }
    }
}
