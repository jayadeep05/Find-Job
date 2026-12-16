package com.rajesh.emailsystem;

import com.rajesh.emailsystem.dto.PdfImportResponse;
import com.rajesh.emailsystem.model.RecruiterContact;
import com.rajesh.emailsystem.model.SmtpSettings;
import com.rajesh.emailsystem.repository.RecruiterContactRepository;
import com.rajesh.emailsystem.service.EmailParserService;
import com.rajesh.emailsystem.service.JobPdfParserService;
import com.rajesh.emailsystem.service.SmtpSettingsService;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

class JobPdfParserServiceTest {

    @Test
    void extractsAllSixJavaBackendAndFullstackSectionsWithLocationAndBlocksConfiguredDomain() {
        EmailParserService parser = new EmailParserService("blocked.example");
        RecruiterContactRepository contactRepo = Mockito.mock(RecruiterContactRepository.class);
        SmtpSettingsService smtpService = Mockito.mock(SmtpSettingsService.class);

        SmtpSettings settings = new SmtpSettings();
        settings.setBlockedDomains("blocked.example");
        when(smtpService.getOrCreateEntity(any())).thenReturn(settings);
        when(contactRepo.findByUserIdAndEmailIgnoreCase(any(), anyString())).thenReturn(Optional.empty());
        when(contactRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        String samplePdfText = """
                Pan India : Frontend Developer ( All Jobs containing 'Angular | React' )
                frontend.only@ignored.com
                Pan India : Java Backend Developer ( All Jobs containing 'Java|Spring|Backend' but not containing 'Angular | React' )
                iti.mittal@q1tech.com , sruti@people-
                click.com , hr@blocked.example
                Pan India : Fullstack developer Developer ( All Jobs containing 'Java|Spring|Springboot|kafka|hibernate' and containing 'angular|react|spring mvc|ui|javascript|Fullstack| frontend and backend' )
                fullstack.pan@xebia.com
                Shared by BIT Advisory - To Join write to bansalitadvisory@gmail.com for Daily Email
                18
                Delhi NCR Jobs : Fullstack developer Developer ( All Jobs containing 'Java|Spring' and containing 'angular|react' )
                kratika@gitcsindia.com
                Delhi NCR Jobs : Java Backend Developer ( All Jobs containing 'Java|Spring' but not containing 'Angular' )
                info@mathesislabs.com
                Others : Fullstack developer Developer ( All Jobs containing 'Java|Spring|Springboot' and containing 'angular|react|Fullstack' )
                fullstack.other@epam.com
                Others : Java Backend Developer ( All Jobs containing 'Java|Spring' but not containing 'Angular' )
                saif@blocked.example , rathod@silverlinktechnologies.com
                Others : Python ( All Jobs containing 'Python' )
                python@ignored.com
                """;

        JobPdfParserService service = new JobPdfParserService(
                "../email-pdf-days-wise", parser, contactRepo, smtpService);

        PdfImportResponse res = service.parseAndPersist("sample.pdf", samplePdfText, List.of());

        assertEquals(9, res.totalDetected());
        assertEquals(2, res.blockedSkipped());
        assertEquals(7, res.newlyAdded());

        List<RecruiterContact> added = res.addedContacts();
        List<String> addedEmails = added.stream().map(RecruiterContact::getEmail).toList();
        assertTrue(addedEmails.contains("fullstack.pan@xebia.com"));
        assertTrue(addedEmails.contains("fullstack.other@epam.com"));
        assertTrue(addedEmails.contains("sruti@people-click.com"));
        assertFalse(addedEmails.contains("frontend.only@ignored.com"));
        assertFalse(addedEmails.contains("bansalitadvisory@gmail.com"));
        assertFalse(addedEmails.contains("hr@blocked.example"));

        RecruiterContact ncrFullstack = added.stream()
                .filter(c -> c.getEmail().equals("kratika@gitcsindia.com")).findFirst().orElseThrow();
        assertEquals("Delhi NCR", ncrFullstack.getLocation());
        assertEquals("Fullstack (Java)", ncrFullstack.getJobCategory());
        assertNotNull(ncrFullstack.getDatewiseimport());
    }

    @Test
    void repairsTruncatedDomainsAndSupportsAllEmailsModeWithMailtoAnnotations() throws Exception {
        EmailParserService parser = new EmailParserService();
        RecruiterContactRepository contactRepo = Mockito.mock(RecruiterContactRepository.class);
        SmtpSettingsService smtpService = Mockito.mock(SmtpSettingsService.class);
        JobPdfParserService service = new JobPdfParserService(
                "../email-pdf-days-wise", parser, contactRepo, smtpService);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 10);
                cs.newLineAtOffset(40, 760);
                cs.showText("Bengaluru Jobs : Java Backend Developer ( All Jobs containing 'Java' )");
                cs.newLineAtOffset(0, -16);
                cs.showText("Nithiya.c@voltoconsulting.co , javed.m@e- , logo@2x.png , hr@realco.in");
                cs.endText();
            }
            addMailto(page, "mailto:Nithiya.c@voltoconsulting.com");
            addMailto(page, "mailto:javed.m@e-solutionsinc.com");
            doc.save(out);
        }

        byte[] pdfBytes = out.toByteArray();

        JobPdfParserService.ExtractionResult catResult = service.extractFromPdfBytes(
                pdfBytes,
                JobPdfParserService.MODE_CATEGORY,
                List.of(JobPdfParserService.CAT_BENGALURU_JAVA_BACKEND)
        );
        assertEquals(3, catResult.emailMetadata().size());
        assertTrue(catResult.emailMetadata().containsKey("nithiya.c@voltoconsulting.com"));
        assertTrue(catResult.emailMetadata().containsKey("javed.m@e-solutionsinc.com"));
        assertTrue(catResult.emailMetadata().containsKey("hr@realco.in"));
        assertFalse(catResult.emailMetadata().containsKey("nithiya.c@voltoconsulting.co"));
        assertFalse(catResult.emailMetadata().containsKey("logo@2x.png"));
        assertTrue(catResult.emailMetadata().get("nithiya.c@voltoconsulting.com").repaired);
        assertTrue(catResult.emailMetadata().get("javed.m@e-solutionsinc.com").repaired);
        assertTrue(catResult.emailMetadata().get("nithiya.c@voltoconsulting.com").locations.contains("Bengaluru"));

        JobPdfParserService.ExtractionResult allResult = service.extractFromPdfBytes(
                pdfBytes,
                JobPdfParserService.MODE_ALL_EMAILS,
                List.of()
        );
        assertEquals(3, allResult.emailMetadata().size());
        assertTrue(allResult.emailMetadata().containsKey("nithiya.c@voltoconsulting.com"));
        assertTrue(allResult.emailMetadata().containsKey("javed.m@e-solutionsinc.com"));
        assertTrue(allResult.emailMetadata().containsKey("hr@realco.in"));
    }

    @Test
    void autoDetectsAllRolesAndLocationsAcrossNonJavaSectionsAndNormalizesLabels() throws Exception {
        EmailParserService parser = new EmailParserService();
        RecruiterContactRepository contactRepo = Mockito.mock(RecruiterContactRepository.class);
        SmtpSettingsService smtpService = Mockito.mock(SmtpSettingsService.class);
        JobPdfParserService service = new JobPdfParserService(
                "../email-pdf-days-wise", parser, contactRepo, smtpService);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 10);
                cs.setLeading(14f);
                cs.newLineAtOffset(40, 760);
                cs.showText("Pan India : Python ( All Jobs containing 'Python' )");
                cs.newLine();
                cs.showText("py.hr@exampletech.com");
                cs.newLine();
                cs.showText("Dubai Job : .Net Full Stack Developer ( All Jobs containing '.Net' )");
                cs.newLine();
                cs.showText("dotnet@dubaico.ae");
                cs.newLine();
                cs.showText("Bengaluru Jobs : Frontend Developer ( All Jobs containing 'React|Angular' )");
                cs.newLine();
                cs.showText("react@blrcorp.in");
                cs.newLine();
                cs.showText("Mumbai Pune jobs : Fullstack developer Developer ( All Jobs containing 'Java|React' )");
                cs.newLine();
                cs.showText("fs@pune.org");
                cs.newLine();
                cs.showText("USA : All EmailIds");
                cs.newLine();
                cs.showText("ignored.meta@example.com");
                cs.endText();
            }
            doc.save(out);
        }

        JobPdfParserService.ExtractionResult res = service.extractFromPdfBytes(
                out.toByteArray(), JobPdfParserService.MODE_AUTO_DETECT, List.of());

        assertEquals(4, res.emailMetadata().size());
        assertTrue(res.emailMetadata().get("py.hr@exampletech.com").categories.contains("Python"));
        assertTrue(res.emailMetadata().get("py.hr@exampletech.com").locations.contains("Pan India"));
        assertTrue(res.emailMetadata().get("dotnet@dubaico.ae").categories.contains(".Net Full Stack Developer"));
        assertTrue(res.emailMetadata().get("dotnet@dubaico.ae").locations.contains("Dubai"));
        assertTrue(res.emailMetadata().get("react@blrcorp.in").categories.contains("Frontend Developer"));
        assertTrue(res.emailMetadata().get("fs@pune.org").categories.contains("Fullstack (Java)"));
        assertTrue(res.emailMetadata().get("fs@pune.org").locations.contains("Mumbai / Pune"));
        assertFalse(res.emailMetadata().containsKey("ignored.meta@example.com"));
    }

    @Test
    void autoDetectFallsBackToAllEmailsForUnstructuredPdfs() throws Exception {
        EmailParserService parser = new EmailParserService();
        RecruiterContactRepository contactRepo = Mockito.mock(RecruiterContactRepository.class);
        SmtpSettingsService smtpService = Mockito.mock(SmtpSettingsService.class);
        JobPdfParserService service = new JobPdfParserService(
                "../email-pdf-days-wise", parser, contactRepo, smtpService);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 10);
                cs.newLineAtOffset(40, 760);
                cs.showText("Recruiter Directory: contact talent@unstructured.io or careers@plainlist.org");
                cs.endText();
            }
            doc.save(out);
        }

        JobPdfParserService.ExtractionResult res = service.extractFromPdfBytes(
                out.toByteArray(), JobPdfParserService.MODE_AUTO_DETECT, List.of());
        assertEquals(2, res.emailMetadata().size());
        assertTrue(res.emailMetadata().containsKey("talent@unstructured.io"));
        assertTrue(res.emailMetadata().containsKey("careers@plainlist.org"));
    }

    @Test
    void extractsPlaceWiseAndExperienceWiseFromStructuredTableAndPlainText() throws Exception {
        EmailParserService parser = new EmailParserService();
        RecruiterContactRepository contactRepo = Mockito.mock(RecruiterContactRepository.class);
        SmtpSettingsService smtpService = Mockito.mock(SmtpSettingsService.class);
        JobPdfParserService service = new JobPdfParserService(
                "../email-pdf-days-wise", parser, contactRepo, smtpService);

        // Structured table page matching Contact Info | Experience | Raw Text columns
        ByteArrayOutputStream tableOut = new ByteArrayOutputStream();
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                writeAt(cs, font, 10, 40, 790, "Bengaluru_Jobs");
                writeAt(cs, font, 10, 145, 760, "Contact Info");
                writeAt(cs, font, 10, 237, 760, "Experience");
                writeAt(cs, font, 10, 423, 760, "Raw Text");
                writeAt(cs, font, 8, 115, 680, "amar@valuemomentum.com");
                writeAt(cs, font, 9, 230, 680, "4 , 5 , 6 , 7 , 8");
                writeAt(cs, font, 9, 295, 680, "Locations: Hyderabad | Pune | Coimbatore");
            }
            doc.save(tableOut);
        }

        JobPdfParserService.ExtractionResult tableRes = service.extractFromPdfBytes(
                tableOut.toByteArray(), JobPdfParserService.MODE_AUTO_DETECT, List.of());
        JobPdfParserService.ExtractedMetadata m = tableRes.emailMetadata().get("amar@valuemomentum.com");
        assertNotNull(m);
        assertEquals(4, m.experienceYears.first());
        assertEquals(8, m.experienceYears.last());
        assertTrue(m.locations.contains("Bengaluru"));
        assertTrue(m.locations.contains("Hyderabad"));
        assertTrue(m.locations.contains("Pune"));
        assertTrue(m.locations.contains("Coimbatore"));

        // Plain-text fallback PDF with Experience & Locations around email
        ByteArrayOutputStream plainOut = new ByteArrayOutputStream();
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                writeAt(cs, font, 10, 40, 750, "Hiring Python Dev | Experience: 2-5 Years | Locations: Noida | Jaipur");
                writeAt(cs, font, 10, 40, 732, "Apply at jobs@plainexp.io");
            }
            doc.save(plainOut);
        }

        JobPdfParserService.ExtractionResult plainRes = service.extractFromPdfBytes(
                plainOut.toByteArray(), JobPdfParserService.MODE_AUTO_DETECT, List.of());
        JobPdfParserService.ExtractedMetadata pm = plainRes.emailMetadata().get("jobs@plainexp.io");
        assertNotNull(pm);
        assertEquals(2, pm.experienceYears.first());
        assertEquals(5, pm.experienceYears.last());
        assertTrue(pm.locations.contains("Noida"));
        assertTrue(pm.locations.contains("Jaipur"));
    }

    @Test
    void managesSharedAdminPdfLibraryWithPathSafetyAndUserExtraction() throws Exception {
        java.nio.file.Path tempDir = java.nio.file.Files.createTempDirectory("outreach-shared-pdf-test");
        try {
            EmailParserService parser = new EmailParserService();
            RecruiterContactRepository contactRepo = Mockito.mock(RecruiterContactRepository.class);
            SmtpSettingsService smtpService = Mockito.mock(SmtpSettingsService.class);
            com.rajesh.emailsystem.model.AppUser regularUser = new com.rajesh.emailsystem.model.AppUser();
            regularUser.setId(5L);
            regularUser.setUsername("member@example.com");
            SmtpSettings settings = new SmtpSettings();
            settings.setBlockedDomains("");
            when(smtpService.getOrCreateEntity(regularUser)).thenReturn(settings);
            when(contactRepo.existsByUserIdAndEmailIgnoreCase(5L, "lead@sharedpdf.io")).thenReturn(false);

            ByteArrayOutputStream pdfBytes = new ByteArrayOutputStream();
            try (PDDocument doc = new PDDocument()) {
                PDPage page = new PDPage(PDRectangle.A4);
                doc.addPage(page);
                PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    writeAt(cs, font, 10, 40, 760, "Hyderabad Jobs : Python ( All Jobs containing 'Python' )");
                    writeAt(cs, font, 10, 40, 742, "lead@sharedpdf.io");
                }
                doc.save(pdfBytes);
            }

            JobPdfParserService service = new JobPdfParserService(tempDir.toString(), parser, contactRepo, smtpService);
            org.springframework.mock.web.MockMultipartFile upload =
                    new org.springframework.mock.web.MockMultipartFile(
                            "file", "Daily-2026-12-15.pdf", "application/pdf", pdfBytes.toByteArray());

            var saved = service.storeSharedPdf(upload);
            assertEquals("Daily-2026-12-15.pdf", saved.fileName());
            assertEquals(1, service.listSharedPdfs().size());

            var preview = service.previewFromSharedFile(
                    regularUser, "Daily-2026-12-15.pdf", JobPdfParserService.MODE_AUTO_DETECT, List.of());
            assertEquals(1, preview.newCount());
            assertEquals("lead@sharedpdf.io", preview.items().get(0).email());
            assertEquals("Hyderabad", preview.items().get(0).location());
            assertEquals("Python", preview.items().get(0).jobCategory());

            // Disk cache survives a fresh in-memory cache clear and reports READY + per-user newForMeCount
            service.clearExtractionCache();
            var sharedList = service.listSharedPdfs(regularUser);
            assertEquals("READY", sharedList.get(0).scanStatus());
            assertEquals(1, sharedList.get(0).emailCount());
            assertEquals(1, sharedList.get(0).roleCount());
            assertEquals(1, sharedList.get(0).placeCount());
            assertEquals(1, sharedList.get(0).newForMeCount());

            // Repeat preview hits extraction cache while still evaluating per-user NEW/DUPLICATE state
            when(contactRepo.existsByUserIdAndEmailIgnoreCase(5L, "lead@sharedpdf.io")).thenReturn(true);
            var cachedPreview = service.previewFromSharedFile(
                    regularUser, "Daily-2026-12-15.pdf", JobPdfParserService.MODE_AUTO_DETECT, List.of());
            assertEquals(0, cachedPreview.newCount());
            assertEquals(1, cachedPreview.duplicateCount());

            // Path traversal must be rejected
            assertThrows(IllegalArgumentException.class, () -> service.deleteSharedPdf("../secret.pdf"));

            assertTrue(service.deleteSharedPdf("Daily-2026-12-15.pdf"));
            assertTrue(service.listSharedPdfs().isEmpty());
        } finally {
            try (var walk = java.nio.file.Files.walk(tempDir)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                    try { java.nio.file.Files.deleteIfExists(p); } catch (Exception ignored) {}
                });
            }
        }
    }

    private void writeAt(PDPageContentStream cs, PDType1Font font, float size, float x, float y, String text) throws Exception {
        cs.beginText();
        cs.setFont(font, size);
        cs.newLineAtOffset(x, y);
        cs.showText(text);
        cs.endText();
    }

    private void addMailto(PDPage page, String uriStr) throws Exception {
        PDAnnotationLink link = new PDAnnotationLink();
        link.setRectangle(new PDRectangle(40, 740, 100, 12));
        PDActionURI action = new PDActionURI();
        action.setURI(uriStr);
        link.setAction(action);
        page.getAnnotations().add(link);
    }
}
