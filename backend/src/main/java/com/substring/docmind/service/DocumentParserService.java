package com.substring.docmind.service;

import com.substring.docmind.exception.DocumentProcessingException;
import jakarta.annotation.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.pdf.PagePdfDocumentReader;
import org.springframework.ai.reader.pdf.config.PdfDocumentReaderConfig;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

@Service
public class DocumentParserService {

    private final static Logger log= LoggerFactory.getLogger(DocumentParserService.class);

    public List<Document> parse(MultipartFile file) {


        String fileName = file.getOriginalFilename() !=null ? file.getOriginalFilename() : "document";
        String contentType = file.getContentType() != null ? file.getContentType().toLowerCase() : "";

        log.info("Parsing document: {},size: {} bytes,contentType: {}",fileName,file.getSize(),contentType);


        try
        {

            Resource resource = new ByteArrayResource(file.getBytes()){

                public @Nullable String getFileName(){
                    return fileName;
                }
            };

            if (fileName.toLowerCase().endsWith(".pdf") || contentType.contains("pdf")){
                return parsePdf(resource);
            }
            else {
                return parseGenericFile(resource);
            }


        } catch (IOException e){

            log.error("Failed to read file bytes {}",fileName,e);
            throw new DocumentProcessingException("Could not read uploaded file : "+fileName,e);
        } catch (Exception e) {
            throw new DocumentProcessingException("Failed to parse document content: "+ fileName,e);
        }





    }

    private List<Document> parseGenericFile(Resource resource) {

        PdfDocumentReaderConfig config = PdfDocumentReaderConfig.builder()
                .withPageBottomMargin(0)
                .withPageTopMargin(0)

                .build();

        PagePdfDocumentReader documentReader = new PagePdfDocumentReader(resource,config);

        return null;
    }

//    private List<Document> parsePdf(Resource resource) {
//        TikaDocumentReader tikaDocumentReader = new TikaDocumentReader(resource);
//        return tikaDocumentReader.read();
//    }

    private List<Document> parsePdf(Resource resource) {

        PdfDocumentReaderConfig config =
                PdfDocumentReaderConfig.builder()
                        .withPageTopMargin(0)
                        .withPageBottomMargin(0)
                        .build();

        PagePdfDocumentReader documentReader =
                new PagePdfDocumentReader(resource, config);

        List<Document> parsedDocs = documentReader.read();

        log.info("Total parsed documents: {}", parsedDocs.size());

        for (int i = 0; i < parsedDocs.size(); i++) {
            Document doc = parsedDocs.get(i);

            log.info("Parsed document index: {}", i);
            log.info("Parsed document length: {}", doc.getText().length());
            log.info("Parsed document metadata: {}", doc.getMetadata());
        }

        return parsedDocs;
    }
}
