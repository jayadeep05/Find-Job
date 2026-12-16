package com.rajesh.emailsystem.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rajesh.emailsystem.dto.PdfConfirmImportRequest;
import com.rajesh.emailsystem.dto.PdfImportResponse;
import com.rajesh.emailsystem.dto.PdfPreviewItem;
import com.rajesh.emailsystem.dto.PdfPreviewResponse;
import com.rajesh.emailsystem.dto.SharedPdfInfo;
import com.rajesh.emailsystem.model.AppUser;
import com.rajesh.emailsystem.model.RecruiterContact;
import com.rajesh.emailsystem.repository.RecruiterContactRepository;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

@Service
public class JobPdfParserService {

    public static final String MODE_AUTO_DETECT = "AUTO_DETECT";
    public static final String MODE_CATEGORY = "CATEGORY";
    public static final String MODE_ALL_EMAILS = "ALL_EMAILS";
    public static final String CAT_ALL_ROLES = "ALL_ROLES";

    public static final String CAT_PAN_INDIA_JAVA_BACKEND = "PAN_INDIA_JAVA_BACKEND";
    public static final String CAT_PAN_INDIA_FULLSTACK = "PAN_INDIA_FULLSTACK";
    public static final String CAT_DELHI_NCR_JAVA_BACKEND = "DELHI_NCR_JAVA_BACKEND";
    public static final String CAT_DELHI_NCR_FULLSTACK = "DELHI_NCR_FULLSTACK";
    public static final String CAT_OTHERS_JAVA_BACKEND = "OTHERS_JAVA_BACKEND";
    public static final String CAT_OTHERS_FULLSTACK = "OTHERS_FULLSTACK";
    public static final String CAT_REMOTE_WFH_JAVA_BACKEND = "REMOTE_WFH_JAVA_BACKEND";
    public static final String CAT_REMOTE_WFH_FULLSTACK = "REMOTE_WFH_FULLSTACK";
    public static final String CAT_BENGALURU_JAVA_BACKEND = "BENGALURU_JAVA_BACKEND";
    public static final String CAT_BENGALURU_FULLSTACK = "BENGALURU_FULLSTACK";
    public static final String CAT_HYDERABAD_JAVA_BACKEND = "HYDERABAD_JAVA_BACKEND";
    public static final String CAT_HYDERABAD_FULLSTACK = "HYDERABAD_FULLSTACK";
    public static final String CAT_CHENNAI_JAVA_BACKEND = "CHENNAI_JAVA_BACKEND";
    public static final String CAT_CHENNAI_FULLSTACK = "CHENNAI_FULLSTACK";
    public static final String CAT_KOLKATA_JAVA_BACKEND = "KOLKATA_JAVA_BACKEND";
    public static final String CAT_KOLKATA_FULLSTACK = "KOLKATA_FULLSTACK";
    public static final String CAT_MUMBAI_PUNE_JAVA_BACKEND = "MUMBAI_PUNE_JAVA_BACKEND";
    public static final String CAT_MUMBAI_PUNE_FULLSTACK = "MUMBAI_PUNE_FULLSTACK";
    public static final String CAT_USA_JAVA_BACKEND = "USA_JAVA_BACKEND";
    public static final String CAT_USA_FULLSTACK = "USA_FULLSTACK";

    private static final List<String> DEFAULT_CATEGORIES = List.of(
            CAT_PAN_INDIA_JAVA_BACKEND,
            CAT_PAN_INDIA_FULLSTACK,
            CAT_DELHI_NCR_JAVA_BACKEND,
            CAT_DELHI_NCR_FULLSTACK,
            CAT_OTHERS_JAVA_BACKEND,
            CAT_OTHERS_FULLSTACK
    );

    private static final Map<String, CategorySpec> CATEGORY_SPECS = buildCategorySpecs();

    private static final Pattern SECTION_HEADER_PATTERN = Pattern.compile(
            "(?im)^((?:Pan\\s+India|India|Bengaluru\\s+Jobs?|Bangalore\\s+Jobs?|Chennai\\s+Jobs?|Delhi\\s+NCR\\s+Jobs?|Noida\\s+Jobs?|Gurgaon\\s+Jobs?|Gurugram\\s+Jobs?|Dubai\\s+Jobs?|Hyderabad\\s+Jobs?|Kolkata\\s+Jobs?|Mumbai\\s+Pune\\s+Jobs?|Mumbai\\s+Jobs?|Pune\\s+Jobs?|Others|Remote\\s+WFH\\s+Jobs?|WFH\\s+Jobs?|USA|UK\\s+Jobs?|Europe\\s+Jobs?|Canada\\s+Jobs?|Singapore\\s+Jobs?|Global\\s+Jobs?)\\s*:\\s*[^\\r\\n]+)");

    private static final Pattern META_ROLE_PATTERN = Pattern.compile(
            "(?i)^(?:all\\s+email\\s*ids?|total|count|summary|page|index|table\\s+of\\s+contents|\\d+\\s*)$");

    private static final Pattern BANNER_LOCATION_PATTERN = Pattern.compile(
            "(?i)^((?:Pan[ _]+India|Bengaluru|Bangalore|Chennai|Delhi[ _]+NCR|Noida|Gurgaon|Gurugram|Dubai|Hyderabad|Kolkata|Mumbai[ _]+Pune|Mumbai|Pune|Remote[ _]+WFH|WFH|USA|UK|Europe|Canada|Singapore|Others))(?:[ _]+Jobs?)?$");

    private static final Pattern RAW_LOCATIONS_LINE_PATTERN = Pattern.compile(
            "(?i)\\bLocations?\\s*:\\s*([^\\r\\n]{2,120})");

    private static final Pattern RAW_EXP_PATTERN = Pattern.compile(
            "(?i)(?:Experience\\s*[:\\-]?\\s*)?(\\d{1,2})\\s*(?:[-–—to]+|\\s+to\\s+)\\s*(\\d{1,2})\\s*\\+?\\s*(?:years?|yrs?)\\b"
                    + "|\\b(\\d{1,2})\\s*\\+\\s*(?:years?|yrs?)\\b"
                    + "|\\bExperience\\s*[:\\-]\\s*(\\d{1,2})\\s*(?:years?|yrs?)?\\b"
                    + "|\\b(freshers?|entry[\\s\\-]*level)\\b");

    private static final Set<String> KNOWN_CITY_TOKENS = Set.of(
            "bengaluru", "bangalore", "hyderabad", "pune", "mumbai", "chennai",
            "delhi", "new delhi", "delhi ncr", "ncr", "noida", "greater noida",
            "gurgaon", "gurugram", "kolkata", "coimbatore", "ahmedabad", "kochi",
            "jaipur", "indore", "chandigarh", "trivandrum", "thiruvananthapuram",
            "nagpur", "bhubaneswar", "mysuru", "mysore", "vadodara", "surat",
            "lucknow", "patna", "remote", "wfh", "pan india", "dubai", "usa", "uk", "canada", "singapore"
    );

    // Matches broken wrapped domain fragments like "javed.m@e-" or "259@synnect-group-llc-"
    private static final Pattern BROKEN_AT_TOKEN_PATTERN = Pattern.compile(
            "([a-zA-Z0-9._%+\\-]+@[a-zA-Z0-9.\\-]*-)\\s*(?=[,\\r\\n]|$)");

    private static final Logger log = LoggerFactory.getLogger(JobPdfParserService.class);
    private static final int MAX_CACHE_ENTRIES = 24;

    private final Path pdfDaysDir;
    private final EmailParserService emailParserService;
    private final RecruiterContactRepository contactRepo;
    private final SmtpSettingsService smtpSettingsService;
    private final ObjectMapper cacheMapper = new ObjectMapper();
    private final Set<String> scanningFiles = ConcurrentHashMap.newKeySet();
    private final ExecutorService preScanExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "pdf-prescan");
        t.setDaemon(true);
        return t;
    });

    private final Map<String, ExtractionResult> extractionCache = Collections.synchronizedMap(
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, ExtractionResult> eldest) {
                    return size() > MAX_CACHE_ENTRIES;
                }
            });

    public JobPdfParserService(
            @Value("${app.storage.pdf-days-dir:../email-pdf-days-wise}") String pdfDaysDir,
            EmailParserService emailParserService,
            RecruiterContactRepository contactRepo,
            SmtpSettingsService smtpSettingsService) {
        this.pdfDaysDir = Paths.get(pdfDaysDir).toAbsolutePath().normalize();
        this.emailParserService = emailParserService;
        this.contactRepo = contactRepo;
        this.smtpSettingsService = smtpSettingsService;
    }

    private static Map<String, CategorySpec> buildCategorySpecs() {
        Map<String, CategorySpec> map = new LinkedHashMap<>();
        registerPair(map, CAT_PAN_INDIA_JAVA_BACKEND, CAT_PAN_INDIA_FULLSTACK, "(?:Pan\\s+)?India", "Pan India");
        registerPair(map, CAT_DELHI_NCR_JAVA_BACKEND, CAT_DELHI_NCR_FULLSTACK, "Delhi\\s+NCR\\s+Jobs?", "Delhi NCR");
        registerPair(map, CAT_BENGALURU_JAVA_BACKEND, CAT_BENGALURU_FULLSTACK, "Bengaluru\\s+Jobs?", "Bengaluru");
        registerPair(map, CAT_HYDERABAD_JAVA_BACKEND, CAT_HYDERABAD_FULLSTACK, "Hyderabad\\s+Jobs?", "Hyderabad");
        registerPair(map, CAT_CHENNAI_JAVA_BACKEND, CAT_CHENNAI_FULLSTACK, "Chennai\\s+Jobs?", "Chennai");
        registerPair(map, CAT_KOLKATA_JAVA_BACKEND, CAT_KOLKATA_FULLSTACK, "Kolkata\\s+Jobs?", "Kolkata");
        registerPair(map, CAT_MUMBAI_PUNE_JAVA_BACKEND, CAT_MUMBAI_PUNE_FULLSTACK, "(?:Mumbai\\s+Pune|Mumbai|Pune)\\s+Jobs?", "Mumbai / Pune");
        registerPair(map, CAT_OTHERS_JAVA_BACKEND, CAT_OTHERS_FULLSTACK, "Others", "Others");
        registerPair(map, CAT_REMOTE_WFH_JAVA_BACKEND, CAT_REMOTE_WFH_FULLSTACK, "Remote\\s+WFH\\s+Jobs?", "Remote WFH");
        registerPair(map, CAT_USA_JAVA_BACKEND, CAT_USA_FULLSTACK, "USA", "USA");
        return Collections.unmodifiableMap(map);
    }

    private static void registerPair(
            Map<String, CategorySpec> map,
            String backendKey,
            String fullstackKey,
            String locationRegex,
            String locationLabel) {
        map.put(backendKey, new CategorySpec(
                Pattern.compile(locationRegex + "\\s*:\\s*Java\\s+Backend\\s+Developer", Pattern.CASE_INSENSITIVE),
                locationLabel, "Java Backend", true));
        map.put(fullstackKey, new CategorySpec(
                Pattern.compile(locationRegex + "\\s*:\\s*Fullstack\\s+developer", Pattern.CASE_INSENSITIVE),
                locationLabel, "Fullstack (Java)", true));
    }

    @EventListener(ApplicationReadyEvent.class)
    public void preScanSharedPdfsOnStartup() {
        Path sharedDir = resolveSharedPdfDir();
        if (!Files.exists(sharedDir)) {
            return;
        }
        try (Stream<Path> files = Files.list(sharedDir)) {
            files.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".pdf"))
                    .sorted(Comparator.comparing(p -> p.getFileName().toString(), Comparator.reverseOrder()))
                    .forEach(this::enqueuePreScan);
        } catch (IOException ignored) {
        }
    }

    private void enqueuePreScan(Path pdfPath) {
        String key = pdfPath.getFileName().toString();
        try {
            String cacheKey = buildCacheKey(pdfPath, MODE_AUTO_DETECT, List.of());
            if (extractionCache.containsKey(cacheKey) || Files.exists(resolveDiskCacheFile(cacheKey))) {
                return;
            }
        } catch (IOException ignored) {
            return;
        }
        if (!scanningFiles.add(key)) {
            return;
        }
        preScanExecutor.submit(() -> {
            try {
                log.info("Pre-scanning shared PDF in background: {}", key);
                long t0 = System.currentTimeMillis();
                extractFromFileCached(pdfPath, null, MODE_AUTO_DETECT, List.of());
                log.info("Pre-scanned shared PDF {} in {} ms", key, System.currentTimeMillis() - t0);
            } catch (Exception ex) {
                log.warn("Background pre-scan failed for {}: {}", key, ex.getMessage());
            } finally {
                scanningFiles.remove(key);
            }
        });
    }

    public List<SharedPdfInfo> listSharedPdfs() {
        return listSharedPdfs(null);
    }

    public List<SharedPdfInfo> listSharedPdfs(AppUser user) {
        Path sharedDir = resolveSharedPdfDir();
        Set<String> existingEmails = new HashSet<>();
        if (user != null && user.getId() != null) {
            List<RecruiterContact> contacts = contactRepo.findByUserId(user.getId());
            if (contacts != null) {
                for (RecruiterContact c : contacts) {
                    if (c.getEmail() != null) {
                        existingEmails.add(c.getEmail().trim().toLowerCase(Locale.ROOT));
                    }
                }
            }
        }
        try {
            Files.createDirectories(sharedDir);
            try (Stream<Path> files = Files.list(sharedDir)) {
                return files
                        .filter(Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".pdf"))
                        .map(p -> toSharedPdfInfo(p, existingEmails))
                        .filter(Objects::nonNull)
                        .sorted(Comparator.comparing(SharedPdfInfo::uploadedAt).reversed()
                                .thenComparing(SharedPdfInfo::fileName))
                        .toList();
            }
        } catch (IOException e) {
            return List.of();
        }
    }

    private SharedPdfInfo toSharedPdfInfo(Path p, Set<String> existingEmails) {
        try {
            String name = p.getFileName().toString();
            long size = Files.size(p);
            java.time.Instant uploadedAt = Files.getLastModifiedTime(p).toInstant();
            String cacheKey = buildCacheKey(p, MODE_AUTO_DETECT, List.of());
            ExtractionResult cached = lookupCacheOnly(cacheKey);
            if (cached != null) {
                Set<String> roles = new HashSet<>();
                Set<String> places = new HashSet<>();
                int newCount = 0;
                for (ExtractedMetadata m : cached.emailMetadata.values()) {
                    roles.addAll(m.categories);
                    places.addAll(m.locations);
                    if (!existingEmails.contains(m.email.toLowerCase(Locale.ROOT))) {
                        newCount++;
                    }
                }
                return new SharedPdfInfo(name, size, uploadedAt, "READY",
                        cached.emailMetadata.size(), roles.size(), places.size(), newCount);
            }
            String status = scanningFiles.contains(name) ? "SCANNING" : "PENDING";
            return new SharedPdfInfo(name, size, uploadedAt, status, 0, 0, 0, 0);
        } catch (IOException ex) {
            return null;
        }
    }

    public SharedPdfInfo storeSharedPdf(MultipartFile file) throws IOException {
        Path sharedDir = resolveSharedPdfDir();
        String fileName = validateAndSavePdfToDir(sharedDir, file);
        Path saved = sharedDir.resolve(fileName).normalize();
        invalidateCacheForPath(saved);
        enqueuePreScan(saved);
        return new SharedPdfInfo(
                fileName,
                Files.size(saved),
                Files.getLastModifiedTime(saved).toInstant(),
                "SCANNING", 0, 0, 0, 0
        );
    }

    public boolean deleteSharedPdf(String fileName) throws IOException {
        Path target = resolveSafePdfInDir(resolveSharedPdfDir(), fileName);
        invalidateCacheForPath(target);
        return Files.deleteIfExists(target);
    }

    public PdfPreviewResponse previewFromSharedFile(
            AppUser user,
            String fileName,
            String mode,
            List<String> categories) throws IOException {
        Path target = resolveSafePdfInDir(resolveSharedPdfDir(), fileName);
        String effectiveMode = normalizeMode(mode);
        ExtractionResult result = extractFromFileCached(target, null, effectiveMode, categories);
        return buildPreviewResponse(user, target.getFileName().toString(), effectiveMode, result);
    }

    public void clearExtractionCache() {
        extractionCache.clear();
    }

    private void invalidateCacheForPath(Path path) {
        String prefix = path.toAbsolutePath().normalize() + "|";
        synchronized (extractionCache) {
            extractionCache.keySet().removeIf(k -> k.startsWith(prefix));
        }
    }

    private ExtractionResult lookupCacheOnly(String cacheKey) {
        ExtractionResult mem = extractionCache.get(cacheKey);
        if (mem != null) {
            return mem;
        }
        ExtractionResult disk = readDiskCache(cacheKey);
        if (disk != null) {
            extractionCache.put(cacheKey, disk);
        }
        return disk;
    }

    private ExtractionResult extractFromFileCached(
            Path filePath,
            byte[] preloadedBytes,
            String effectiveMode,
            List<String> categories) throws IOException {
        String cacheKey = buildCacheKey(filePath, effectiveMode, categories);
        ExtractionResult cached = lookupCacheOnly(cacheKey);
        if (cached != null) {
            return cached;
        }
        byte[] bytes = preloadedBytes != null ? preloadedBytes : Files.readAllBytes(filePath);
        ExtractionResult computed = extractFromPdfBytes(bytes, effectiveMode, categories);
        extractionCache.put(cacheKey, computed);
        writeDiskCache(cacheKey, computed);
        return computed;
    }

    private Path resolveDiskCacheFile(String cacheKey) {
        Path cacheDir = resolveSharedPdfDir().resolve(".cache").normalize();
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(cacheKey.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 16; i++) {
                hex.append(String.format("%02x", hash[i]));
            }
            return cacheDir.resolve(hex + ".json");
        } catch (Exception ex) {
            return cacheDir.resolve(Integer.toHexString(cacheKey.hashCode()) + ".json");
        }
    }

    private ExtractionResult readDiskCache(String cacheKey) {
        Path file = resolveDiskCacheFile(cacheKey);
        if (!Files.exists(file) || !Files.isRegularFile(file)) {
            return null;
        }
        try {
            DiskCachedExtraction snap = cacheMapper.readValue(file.toFile(), DiskCachedExtraction.class);
            if (snap == null || snap.items == null) return null;
            Map<String, ExtractedMetadata> map = new LinkedHashMap<>();
            for (DiskCachedItem item : snap.items) {
                ExtractedMetadata meta = new ExtractedMetadata(item.email, item.originalEmail, item.repaired);
                meta.fresherFriendly = item.fresherFriendly;
                if (item.locations != null) meta.locations.addAll(item.locations);
                if (item.categories != null) meta.categories.addAll(item.categories);
                if (item.experienceYears != null) meta.experienceYears.addAll(item.experienceYears);
                map.put(item.email.toLowerCase(Locale.ROOT), meta);
            }
            return new ExtractionResult(
                    snap.matchedSectionNames != null ? snap.matchedSectionNames : List.of(),
                    snap.sectionCounts != null ? snap.sectionCounts : Map.of(),
                    map
            );
        } catch (Exception ex) {
            return null;
        }
    }

    private void writeDiskCache(String cacheKey, ExtractionResult result) {
        try {
            Path file = resolveDiskCacheFile(cacheKey);
            Files.createDirectories(file.getParent());
            List<DiskCachedItem> items = new ArrayList<>(result.emailMetadata.size());
            for (ExtractedMetadata m : result.emailMetadata.values()) {
                items.add(new DiskCachedItem(
                        m.email, m.originalEmail, m.repaired, m.fresherFriendly,
                        new ArrayList<>(m.locations),
                        new ArrayList<>(m.categories),
                        new ArrayList<>(m.experienceYears)
                ));
            }
            DiskCachedExtraction snap = new DiskCachedExtraction(
                    result.matchedSectionNames,
                    result.sectionCounts,
                    items
            );
            Path tmp = Files.createTempFile(file.getParent(), "cache-", ".tmp");
            try {
                cacheMapper.writeValue(tmp.toFile(), snap);
                try {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException ex) {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (Exception ex) {
            log.debug("Could not write PDF disk cache: {}", ex.getMessage());
        }
    }

    private String buildCacheKey(Path filePath, String effectiveMode, List<String> categories) throws IOException {
        Path normalized = filePath.toAbsolutePath().normalize();
        long size = Files.size(normalized);
        long modified = Files.getLastModifiedTime(normalized).toMillis();
        String catKey = "";
        if (categories != null && !categories.isEmpty()) {
            List<String> sorted = new ArrayList<>(categories);
            Collections.sort(sorted);
            catKey = String.join(",", sorted);
        }
        return normalized + "|" + size + "|" + modified + "|" + effectiveMode + "|" + catKey;
    }

    private String validateAndSavePdfToDir(Path targetDir, MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Please select a non-empty PDF file.");
        }
        String original = StringUtils.cleanPath(
                file.getOriginalFilename() != null ? file.getOriginalFilename() : "shared-jobs.pdf");
        String fileName = Paths.get(original).getFileName().toString();
        if (!fileName.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
            throw new IllegalArgumentException("Only .pdf files are supported.");
        }
        byte[] bytes = file.getBytes();
        Files.createDirectories(targetDir);
        Path archiveTarget = targetDir.resolve(fileName).normalize();
        if (!archiveTarget.startsWith(targetDir)) {
            throw new IllegalArgumentException("Invalid PDF file name.");
        }
        Path tempFile = Files.createTempFile(targetDir, "upload-", ".pdf.tmp");
        try {
            Files.write(tempFile, bytes);
            try {
                Files.move(tempFile, archiveTarget, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tempFile, archiveTarget, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tempFile);
        }
        return fileName;
    }

    private Path resolveSafePdfInDir(Path dir, String fileName) {
        if (fileName == null || fileName.isBlank()) {
            throw new IllegalArgumentException("Please specify a PDF file name.");
        }
        String safeName = Paths.get(fileName).getFileName().toString();
        if (!safeName.equals(fileName.trim()) || !safeName.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
            throw new IllegalArgumentException("Invalid PDF file name: " + fileName);
        }
        Path target = dir.resolve(safeName).normalize();
        if (!target.startsWith(dir) || !Files.exists(target) || !Files.isRegularFile(target)) {
            throw new IllegalArgumentException("PDF file not found: " + safeName);
        }
        return target;
    }

    private Path resolveSharedPdfDir() {
        return pdfDaysDir.resolve("shared").normalize();
    }

    public List<String> listFolderPdfs() {
        return listFolderPdfs(null);
    }

    public List<String> listFolderPdfs(AppUser user) {
        Path userDir = resolveUserPdfDir(user);
        try {
            Files.createDirectories(userDir);
            try (Stream<Path> files = Files.list(userDir)) {
                return files
                        .filter(Files::isRegularFile)
                        .map(p -> p.getFileName().toString())
                        .filter(name -> name.toLowerCase(Locale.ROOT).endsWith(".pdf"))
                        .sorted(Comparator.reverseOrder())
                        .toList();
            }
        } catch (IOException e) {
            return List.of();
        }
    }

    public PdfImportResponse importFromUploadedPdf(AppUser user, MultipartFile file, List<String> categories) throws IOException {
        return importFromUploadedPdf(user, file, MODE_CATEGORY, categories);
    }

    public PdfImportResponse importFromUploadedPdf(
            AppUser user,
            MultipartFile file,
            String mode,
            List<String> categories) throws IOException {
        String fileName = validateAndArchivePdf(user, file);
        byte[] bytes = file.getBytes();
        ExtractionResult result = extractFromPdfBytes(bytes, mode, categories);
        return persistExtractionResult(user, fileName, result);
    }

    public PdfImportResponse importFromFolderFile(AppUser user, String fileName, List<String> categories) throws IOException {
        return importFromFolderFile(user, fileName, MODE_CATEGORY, categories);
    }

    public PdfImportResponse importFromFolderFile(
            AppUser user,
            String fileName,
            String mode,
            List<String> categories) throws IOException {
        Path target = resolveFolderPdfTarget(user, fileName);
        String effectiveMode = normalizeMode(mode);
        ExtractionResult result = extractFromFileCached(target, null, effectiveMode, categories);
        return persistExtractionResult(user, target.getFileName().toString(), result);
    }

    public PdfPreviewResponse previewFromUploadedPdf(
            AppUser user,
            MultipartFile file,
            String mode,
            List<String> categories) throws IOException {
        String fileName = validateAndArchivePdf(user, file);
        Path saved = resolveUserPdfDir(user).resolve(fileName).normalize();
        invalidateCacheForPath(saved);
        byte[] bytes = file.getBytes();
        String effectiveMode = normalizeMode(mode);
        ExtractionResult result = extractFromFileCached(saved, bytes, effectiveMode, categories);
        return buildPreviewResponse(user, fileName, effectiveMode, result);
    }

    public PdfPreviewResponse previewFromFolderFile(
            AppUser user,
            String fileName,
            String mode,
            List<String> categories) throws IOException {
        Path target = resolveFolderPdfTarget(user, fileName);
        String effectiveMode = normalizeMode(mode);
        ExtractionResult result = extractFromFileCached(target, null, effectiveMode, categories);
        return buildPreviewResponse(user, target.getFileName().toString(), effectiveMode, result);
    }

    public PdfImportResponse confirmImport(AppUser user, PdfConfirmImportRequest request) {
        String fileName = request.fileName() != null ? request.fileName().trim() : "pdf-import.pdf";
        List<PdfConfirmImportRequest.Item> items = request.items() != null ? request.items() : List.of();

        String blockedDomains = smtpSettingsService.getOrCreateEntity(user).getBlockedDomains();
        List<RecruiterContact> added = new ArrayList<>();
        int duplicates = 0;
        int blocked = 0;
        int detected = 0;
        LocalDate importDate = LocalDate.now(ZoneId.of("Asia/Kolkata"));
        Set<String> seen = new HashSet<>();

        for (PdfConfirmImportRequest.Item item : items) {
            if (item == null || item.email() == null || item.email().isBlank()) {
                continue;
            }
            String email = item.email().trim();
            if (!emailParserService.isPlausibleEmail(email)) {
                continue;
            }
            String lower = email.toLowerCase(Locale.ROOT);
            if (!seen.add(lower)) {
                continue;
            }
            detected++;

            if (emailParserService.isBlockedEmail(email, blockedDomains, user)) {
                blocked++;
                continue;
            }
            Set<String> locTags = splitCsvTags(item.location());
            Set<String> catTags = splitCsvTags(item.jobCategory());
            String expLabel = item.experience() != null ? item.experience().trim() : "";

            Optional<RecruiterContact> existingOpt = user != null
                    ? contactRepo.findByUserIdAndEmailIgnoreCase(user.getId(), email)
                    : Optional.empty();
            if (existingOpt.isPresent()) {
                mergeExistingTagsIfNeeded(existingOpt.get(), locTags, catTags, expLabel, importDate);
                duplicates++;
                continue;
            }

            RecruiterContact contact = emailParserService.buildContactFromEmail(email);
            if (item.firstName() != null && !item.firstName().isBlank()) {
                contact.setFirstName(item.firstName().trim());
            }
            if (item.companyName() != null && !item.companyName().isBlank()) {
                contact.setCompanyName(item.companyName().trim());
            }
            contact.setUser(user);
            contact.setLocation(locTags.isEmpty() ? "PDF Import" : String.join(", ", locTags));
            contact.setJobCategory(String.join(", ", catTags));
            contact.setExperience(expLabel);
            contact.setDatewiseimport(importDate);
            try {
                added.add(contactRepo.save(contact));
            } catch (DataIntegrityViolationException ex) {
                duplicates++;
            }
        }

        return new PdfImportResponse(
                fileName,
                List.of("Confirmed Selection"),
                Map.of("Selected", detected),
                detected,
                added.size(),
                duplicates,
                blocked,
                added
        );
    }

    /**
     * Kept for backwards compatibility — extracts stream text from the summary pages.
     */
    public String extractSummaryTextFromPdf(byte[] pdfBytes) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdfBytes)) {
            int lastSummaryPage = detectLastSummaryPage(doc);
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(false);
            stripper.setStartPage(1);
            int endPage = lastSummaryPage > 0 ? lastSummaryPage : Math.min(doc.getNumberOfPages(), 60);
            stripper.setEndPage(Math.min(doc.getNumberOfPages(), Math.max(1, endPage)));
            return stripper.getText(doc);
        }
    }

    public PdfImportResponse parseAndPersist(String fileName, String rawPdfText, List<String> requestedCategories) {
        return parseAndPersist(null, fileName, rawPdfText, requestedCategories);
    }

    public PdfImportResponse parseAndPersist(
            AppUser user,
            String fileName,
            String rawPdfText,
            List<String> requestedCategories) {
        ExtractionResult result = extractByCategoryFromText(
                rawPdfText,
                requestedCategories,
                CanonicalIndex.empty()
        );
        return persistExtractionResult(user, fileName, result);
    }

    public ExtractionResult extractFromPdfBytes(byte[] pdfBytes, String mode, List<String> requestedCategories) throws IOException {
        String effectiveMode = normalizeMode(mode);
        try (PDDocument doc = Loader.loadPDF(pdfBytes)) {
            // Single PDFBox pass across all pages: builds canonical mailto/text index,
            // detects last summary page, and captures table-column runs in memory.
            SinglePassScan scan = runSinglePassScan(doc);
            CanonicalIndex canonicalIndex = scan.canonicalIndex;
            int lastSummaryPage = scan.lastSummaryPage;

            ExtractionResult result;
            if (MODE_ALL_EMAILS.equals(effectiveMode)) {
                result = extractAllEmailsFromDocument(canonicalIndex);
            } else if (lastSummaryPage > 0) {
                // Read ONLY summary pages (typically ~20 pages) in stream order so 2-column cells stay separated
                PDFTextStripper stripper = new PDFTextStripper();
                stripper.setSortByPosition(false);
                stripper.setStartPage(1);
                stripper.setEndPage(Math.min(doc.getNumberOfPages(), lastSummaryPage));
                String summaryStreamText = stripper.getText(doc);

                result = MODE_AUTO_DETECT.equals(effectiveMode)
                        ? extractAllSectionsFromText(summaryStreamText, canonicalIndex)
                        : extractByCategoryFromText(summaryStreamText, requestedCategories, canonicalIndex);

                if (MODE_AUTO_DETECT.equals(effectiveMode) && result.emailMetadata.isEmpty()) {
                    result = extractAllEmailsFromDocument(canonicalIndex);
                }
            } else {
                result = MODE_AUTO_DETECT.equals(effectiveMode)
                        ? extractAllEmailsFromDocument(canonicalIndex)
                        : new ExtractionResult(List.of(), Map.of(), new LinkedHashMap<>());
            }

            // Pure in-memory place-wise & experience-wise enrichment using captured page snapshots
            int jobPostStartPage = lastSummaryPage > 0 ? lastSummaryPage + 1 : 1;
            enrichFromCapturedPages(scan.pageSnapshots, jobPostStartPage, canonicalIndex, result.emailMetadata);
            return result;
        }
    }

    private SinglePassScan runSinglePassScan(PDDocument doc) throws IOException {
        int totalPages = doc.getNumberOfPages();
        Map<String, String> mailtoEmails = new LinkedHashMap<>();
        List<PageSnapshot> snapshots = new ArrayList<>(totalPages);
        StringBuilder rawFullSorted = new StringBuilder(totalPages * 512);
        int[] lastSummaryRef = {0};
        boolean[] summaryClosedRef = {false};

        PDFTextStripper stripper = new PDFTextStripper() {
            private List<PositionedRun> pageRuns = new ArrayList<>();
            private StringBuilder pageText = new StringBuilder();
            private float pageHeight = 842f;
            private int pageNum = 0;

            @Override
            protected void startPage(PDPage page) throws IOException {
                super.startPage(page);
                pageNum = getCurrentPageNo();
                pageHeight = page.getMediaBox().getHeight();
                pageRuns = new ArrayList<>();
                pageText = new StringBuilder();
            }

            @Override
            protected void writeString(String text, List<TextPosition> textPositions) throws IOException {
                if (text == null) return;
                rawFullSorted.append(text);
                pageText.append(text);
                if (!text.isBlank() && textPositions != null && !textPositions.isEmpty()) {
                    TextPosition first = textPositions.get(0);
                    TextPosition last = textPositions.get(textPositions.size() - 1);
                    float maxX = last.getXDirAdj() + last.getWidthDirAdj();
                    pageRuns.add(new PositionedRun(first.getXDirAdj(), maxX, first.getYDirAdj(), text.trim()));
                }
            }

            @Override
            protected void writeLineSeparator() throws IOException {
                rawFullSorted.append('\n');
                pageText.append('\n');
            }

            @Override
            protected void endPage(PDPage page) throws IOException {
                // Collect mailto: annotations ONCE per page (both for canonical healing and table row matching)
                List<EmailAnchor> rawMailtoAnchors = new ArrayList<>();
                for (PDAnnotation ann : page.getAnnotations()) {
                    if (ann instanceof PDAnnotationLink link && link.getAction() instanceof PDActionURI uri) {
                        String rawUri = uri.getURI();
                        if (rawUri == null || !rawUri.toLowerCase(Locale.ROOT).startsWith("mailto:")) {
                            continue;
                        }
                        float rectTopY = pageHeight - link.getRectangle().getUpperRightY();
                        String emailPart = rawUri.substring(7);
                        int qIdx = emailPart.indexOf('?');
                        if (qIdx >= 0) emailPart = emailPart.substring(0, qIdx);
                        try {
                            emailPart = URLDecoder.decode(emailPart, StandardCharsets.UTF_8);
                        } catch (IllegalArgumentException ignored) {
                        }
                        for (String e : emailParserService.extractUniqueEmails(emailPart)) {
                            mailtoEmails.putIfAbsent(e.toLowerCase(Locale.ROOT), e);
                            if (rectTopY > 60f && rectTopY < pageHeight - 40f) {
                                rawMailtoAnchors.add(new EmailAnchor(e, rectTopY, true));
                            }
                        }
                    }
                }

                // Track summary page range on the fly (only check first 60 pages)
                if (!summaryClosedRef[0] && pageNum <= 60) {
                    String pStr = pageText.toString();
                    if (pStr.contains("All Jobs containing")
                            || pStr.contains("All EmailIds")
                            || pStr.contains("No Pattern identified")
                            || SECTION_HEADER_PATTERN.matcher(pStr).find()) {
                        lastSummaryRef[0] = pageNum;
                    } else if (lastSummaryRef[0] > 0 && pageNum > lastSummaryRef[0] + 1) {
                        summaryClosedRef[0] = true;
                    }
                }

                // Only retain full run list for pages that look like job-post tables (saves RAM)
                boolean hasContact = false;
                boolean hasExp = false;
                String bannerLoc = "";
                for (PositionedRun r : pageRuns) {
                    if (BANNER_LOCATION_PATTERN.matcher(r.text).matches()) {
                        bannerLoc = normalizeBannerLocation(r.text.replaceAll("(?i)[ _]+jobs?$", ""));
                    }
                    String low = r.text.toLowerCase(Locale.ROOT);
                    if (low.contains("contact info")) hasContact = true;
                    if (low.equals("experience") && r.x > 180 && r.x < 300) hasExp = true;
                }
                if ((hasContact && hasExp) || !bannerLoc.isEmpty()) {
                    snapshots.add(new PageSnapshot(pageNum, pageHeight, pageRuns, rawMailtoAnchors, bannerLoc));
                }
                super.endPage(page);
            }
        };
        stripper.setSortByPosition(true);
        stripper.setStartPage(1);
        stripper.setEndPage(totalPages);
        stripper.getText(doc);

        String fullSorted = rawFullSorted.toString();
        Set<String> boilerplateEmails = collectBoilerplateEmails(fullSorted);
        String cleanedFullSorted = cleanPdfText(fullSorted);
        Map<String, String> allCanonical = new LinkedHashMap<>(mailtoEmails);
        for (String e : emailParserService.extractUniqueEmails(cleanedFullSorted)) {
            allCanonical.putIfAbsent(e.toLowerCase(Locale.ROOT), e);
        }
        CanonicalIndex index = new CanonicalIndex(mailtoEmails, allCanonical, cleanedFullSorted, boilerplateEmails);
        return new SinglePassScan(index, lastSummaryRef[0], snapshots);
    }

    private void enrichFromCapturedPages(
            List<PageSnapshot> snapshots,
            int jobPostStartPage,
            CanonicalIndex canonicalIndex,
            Map<String, ExtractedMetadata> emailMetadata) {
        if (emailMetadata.isEmpty()) {
            return;
        }
        int tablePages = 0;
        String activeBannerLoc = "";

        for (PageSnapshot snap : snapshots) {
            if (snap.pageNum < jobPostStartPage) {
                if (!snap.bannerLoc.isEmpty()) {
                    activeBannerLoc = snap.bannerLoc;
                }
                continue;
            }
            if (!snap.bannerLoc.isEmpty()) {
                activeBannerLoc = snap.bannerLoc;
            }
            List<PositionedRun> runs = snap.runs;
            float pageHeight = snap.pageHeight;

            float contactHeaderX = -1f;
            float expHeaderX = -1f;
            float rawHeaderX = -1f;
            float headerY = -1f;

            for (PositionedRun r : runs) {
                Matcher bm = BANNER_LOCATION_PATTERN.matcher(r.text);
                if (bm.matches()) {
                    activeBannerLoc = normalizeBannerLocation(bm.group(1));
                }
                String lower = r.text.toLowerCase(Locale.ROOT);
                if (lower.contains("contact info") && contactHeaderX < 0) {
                    contactHeaderX = r.x;
                    headerY = r.y;
                }
                if (lower.equals("experience") && r.x > 180 && r.x < 300 && expHeaderX < 0) {
                    expHeaderX = r.x;
                    if (headerY < 0) headerY = r.y;
                }
                if (lower.contains("raw text") && rawHeaderX < 0) {
                    rawHeaderX = r.x;
                }
            }

            if (contactHeaderX < 0 || expHeaderX < 0) {
                continue;
            }
            tablePages++;
            float contactStartX = Math.max(85f, contactHeaderX - 36f);
            float expStartX = Math.max(contactStartX + 40f, expHeaderX - 16f);
            float expEndX = rawHeaderX > expStartX ? Math.min(278f, expHeaderX + 42f) : expHeaderX + 42f;
            float contentTopY = headerY > 0 ? headerY + 6f : 70f;
            float contentBottomY = pageHeight - 40f;

            List<PositionedRun> contactRuns = new ArrayList<>();
            List<PositionedRun> expRuns = new ArrayList<>();
            List<PositionedRun> rawRuns = new ArrayList<>();
            for (PositionedRun r : runs) {
                if (r.y <= contentTopY || r.y >= contentBottomY) {
                    continue;
                }
                if (r.x >= expStartX && r.x < expEndX) {
                    expRuns.add(r);
                } else if (r.x >= contactStartX && r.x < expStartX) {
                    contactRuns.add(r);
                } else if (r.x >= expEndX) {
                    rawRuns.add(r);
                }
            }

            List<ExpBlock> expBlocks = clusterExpBlocks(expRuns);
            List<EmailAnchor> emailAnchors = clusterContactEmails(contactRuns, canonicalIndex);

            for (EmailAnchor rawAnchor : snap.mailtoAnchors) {
                if (rawAnchor.yCenter <= contentTopY || rawAnchor.yCenter >= contentBottomY) {
                    continue;
                }
                String lower = rawAnchor.email.toLowerCase(Locale.ROOT);
                if (!canonicalIndex.boilerplateEmails.contains(lower)) {
                    emailAnchors.add(rawAnchor);
                }
            }

            if (emailAnchors.isEmpty()) {
                continue;
            }

            expBlocks.sort(Comparator.comparingDouble(b -> b.yCenter));
            List<EmailAnchor> primaryAnchors = emailAnchors.stream().filter(a -> !a.fromRawMailto).toList();
            Set<String> matchedViaContact = new HashSet<>();

            for (EmailAnchor anchor : primaryAnchors) {
                String lower = anchor.email.toLowerCase(Locale.ROOT);
                ExtractedMetadata meta = emailMetadata.get(lower);
                if (meta == null) {
                    continue;
                }
                matchedViaContact.add(lower);
                if (!activeBannerLoc.isEmpty()) {
                    meta.locations.add(activeBannerLoc);
                }
                ExpBlock nearestExp = findNearestExpBlock(anchor.yCenter, expBlocks);
                if (nearestExp != null) {
                    meta.experienceYears.addAll(nearestExp.years);
                }
            }

            for (EmailAnchor anchor : emailAnchors) {
                if (!anchor.fromRawMailto) continue;
                String lower = anchor.email.toLowerCase(Locale.ROOT);
                if (matchedViaContact.contains(lower)) continue;
                ExtractedMetadata meta = emailMetadata.get(lower);
                if (meta == null) continue;
                if (!activeBannerLoc.isEmpty()) {
                    meta.locations.add(activeBannerLoc);
                }
                ExpBlock nearestExp = findNearestExpBlock(anchor.yCenter, expBlocks);
                if (nearestExp != null && meta.experienceYears.isEmpty()) {
                    meta.experienceYears.addAll(nearestExp.years);
                }
            }

            if (!expBlocks.isEmpty()) {
                for (int i = 0; i < expBlocks.size(); i++) {
                    ExpBlock eb = expBlocks.get(i);
                    float bandTop = (i == 0) ? contentTopY : (expBlocks.get(i - 1).yCenter + eb.yCenter) / 2f;
                    float bandBot = (i + 1 < expBlocks.size()) ? (eb.yCenter + expBlocks.get(i + 1).yCenter) / 2f : contentBottomY;
                    StringBuilder rawBand = new StringBuilder();
                    for (PositionedRun rr : rawRuns) {
                        if (rr.y >= bandTop && rr.y <= bandBot) {
                            rawBand.append(rr.text).append('\n');
                        }
                    }
                    String bandText = rawBand.toString();
                    Set<String> bandLocs = extractCitiesFromRawText(bandText);
                    Set<Integer> bandYears = eb.years.isEmpty() ? extractYearsFromText(bandText) : Set.of();
                    if (bandLocs.isEmpty() && bandYears.isEmpty()) continue;

                    for (EmailAnchor a : emailAnchors) {
                        if (a.yCenter < bandTop || a.yCenter > bandBot) continue;
                        ExtractedMetadata meta = emailMetadata.get(a.email.toLowerCase(Locale.ROOT));
                        if (meta == null) continue;
                        meta.locations.addAll(bandLocs);
                        if (meta.experienceYears.isEmpty()) {
                            meta.experienceYears.addAll(bandYears);
                        }
                    }
                }
            }
        }

        if (tablePages == 0) {
            enrichFromPlainText(canonicalIndex.cleanedFullSortedText, emailMetadata);
        }
    }

    private void enrichFromPlainText(String fullText, Map<String, ExtractedMetadata> emailMetadata) {
        if (fullText == null || fullText.isBlank()) {
            return;
        }
        String lowerText = fullText.toLowerCase(Locale.ROOT);
        for (ExtractedMetadata meta : emailMetadata.values()) {
            int idx = lowerText.indexOf(meta.email.toLowerCase(Locale.ROOT));
            if (idx < 0 && meta.originalEmail != null) {
                idx = lowerText.indexOf(meta.originalEmail.toLowerCase(Locale.ROOT));
            }
            if (idx < 0) continue;
            int start = Math.max(0, idx - 220);
            int end = Math.min(fullText.length(), idx + meta.email.length() + 220);
            String window = fullText.substring(start, end);
            if (meta.experienceYears.isEmpty()) {
                meta.experienceYears.addAll(extractYearsFromText(window));
                if (meta.experienceYears.isEmpty() && window.toLowerCase(Locale.ROOT).matches("(?s).*\\b(freshers?|entry[\\s\\-]*level)\\b.*")) {
                    meta.fresherFriendly = true;
                }
            }
            Set<String> cities = extractCitiesFromRawText(window);
            if (!cities.isEmpty()) {
                meta.locations.remove("PDF Import");
                meta.locations.addAll(cities);
            }
        }
    }

    private List<ExpBlock> clusterExpBlocks(List<PositionedRun> expRuns) {
        List<PositionedRun> sorted = new ArrayList<>(expRuns);
        sorted.sort(Comparator.comparingDouble(r -> r.y));
        List<ExpBlock> blocks = new ArrayList<>();
        List<PositionedRun> current = new ArrayList<>();
        for (PositionedRun r : sorted) {
            if (!current.isEmpty() && r.y - current.get(current.size() - 1).y > 18f) {
                ExpBlock built = buildExpBlock(current);
                if (built != null) blocks.add(built);
                current.clear();
            }
            current.add(r);
        }
        if (!current.isEmpty()) {
            ExpBlock built = buildExpBlock(current);
            if (built != null) blocks.add(built);
        }
        return blocks;
    }

    private ExpBlock buildExpBlock(List<PositionedRun> cluster) {
        StringBuilder sb = new StringBuilder();
        float yMin = Float.MAX_VALUE;
        float yMax = -Float.MAX_VALUE;
        for (PositionedRun r : cluster) {
            sb.append(r.text).append(' ');
            yMin = Math.min(yMin, r.y);
            yMax = Math.max(yMax, r.y);
        }
        Set<Integer> years = new TreeSet<>();
        Matcher num = Pattern.compile("(?<!\\d)(\\d{1,2})(?!\\d)").matcher(sb.toString());
        while (num.find()) {
            int val = Integer.parseInt(num.group(1));
            if (val >= 0 && val <= 25) {
                years.add(val);
            }
        }
        if (years.isEmpty()) {
            return null;
        }
        return new ExpBlock((yMin + yMax) / 2f, years);
    }

    private List<EmailAnchor> clusterContactEmails(List<PositionedRun> contactRuns, CanonicalIndex canonicalIndex) {
        List<PositionedRun> sorted = new ArrayList<>(contactRuns);
        sorted.sort(Comparator.comparingDouble(r -> r.y));
        List<EmailAnchor> anchors = new ArrayList<>();
        List<PositionedRun> current = new ArrayList<>();
        for (PositionedRun r : sorted) {
            if (!current.isEmpty() && r.y - current.get(current.size() - 1).y > 16f) {
                extractContactAnchor(current, canonicalIndex, anchors);
                current.clear();
            }
            current.add(r);
        }
        if (!current.isEmpty()) {
            extractContactAnchor(current, canonicalIndex, anchors);
        }
        return anchors;
    }

    private void extractContactAnchor(List<PositionedRun> cluster, CanonicalIndex canonicalIndex, List<EmailAnchor> out) {
        StringBuilder joined = new StringBuilder();
        float sumY = 0f;
        for (PositionedRun r : cluster) {
            joined.append(r.text).append('\n');
            sumY += r.y;
        }
        float avgY = sumY / cluster.size();
        // Join wrapped lines inside Contact Info cell (e.g. "Ayaan.ansari@huntingcube.co\nm")
        String collapsed = joined.toString().replaceAll("\\s*\\r?\\n\\s*", "");
        List<HealedEmail> found = extractAndHealSectionEmails(collapsed, canonicalIndex);
        if (found.isEmpty()) {
            found = extractAndHealSectionEmails(cleanPdfText(joined.toString()), canonicalIndex);
        }
        for (HealedEmail he : found) {
            if (!canonicalIndex.boilerplateEmails.contains(he.email().toLowerCase(Locale.ROOT))) {
                out.add(new EmailAnchor(he.email(), avgY, false));
            }
        }
    }

    private ExpBlock findNearestExpBlock(float yCenter, List<ExpBlock> blocks) {
        ExpBlock best = null;
        float bestDist = Float.MAX_VALUE;
        for (ExpBlock b : blocks) {
            float d = Math.abs(b.yCenter - yCenter);
            if (d < bestDist) {
                bestDist = d;
                best = b;
            }
        }
        return (best != null && bestDist <= 220f) ? best : null;
    }

    private Set<String> extractCitiesFromRawText(String text) {
        Set<String> cities = new LinkedHashSet<>();
        Matcher m = RAW_LOCATIONS_LINE_PATTERN.matcher(text);
        while (m.find()) {
            String raw = m.group(1);
            for (String token : raw.split("[|/,;&]+|\\band\\b")) {
                String clean = token.trim().replaceAll("[.()]+$", "").trim();
                String lower = clean.toLowerCase(Locale.ROOT);
                if (lower.equals("bangalore") || lower.equals("bengaluru")) {
                    cities.add("Bengaluru");
                } else if (lower.equals("mysore") || lower.equals("mysuru")) {
                    cities.add("Mysuru");
                } else if (lower.equals("gurgaon") || lower.equals("gurugram")) {
                    cities.add("Gurugram");
                } else if (lower.equals("wfh") || lower.equals("remote")) {
                    cities.add("Remote WFH");
                } else if (KNOWN_CITY_TOKENS.contains(lower)) {
                    cities.add(capitalizeCity(clean));
                }
            }
        }
        return cities;
    }

    private String capitalizeCity(String raw) {
        String[] parts = raw.toLowerCase(Locale.ROOT).split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            if (part.equals("ncr") || part.equals("usa") || part.equals("uk") || part.equals("wfh")) {
                sb.append(part.toUpperCase(Locale.ROOT));
            } else {
                sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
            }
        }
        return sb.toString();
    }

    private Set<Integer> extractYearsFromText(String text) {
        Set<Integer> years = new TreeSet<>();
        Matcher m = RAW_EXP_PATTERN.matcher(text);
        while (m.find()) {
            if (m.group(1) != null && m.group(2) != null) {
                int lo = Integer.parseInt(m.group(1));
                int hi = Integer.parseInt(m.group(2));
                if (lo >= 0 && hi >= lo && hi <= 25) {
                    for (int y = lo; y <= hi; y++) years.add(y);
                }
            } else if (m.group(3) != null) {
                int lo = Integer.parseInt(m.group(3));
                if (lo >= 0 && lo <= 20) years.add(lo);
            } else if (m.group(4) != null) {
                int val = Integer.parseInt(m.group(4));
                if (val >= 0 && val <= 25) years.add(val);
            } else if (m.group(5) != null) {
                years.add(0);
            }
        }
        return years;
    }

    private String normalizeBannerLocation(String raw) {
        return normalizeLocationLabel(raw.replace('_', ' '));
    }

    private String formatExperienceLabel(ExtractedMetadata meta) {
        if (meta.experienceYears.isEmpty()) {
            return meta.fresherFriendly ? "Fresher" : "";
        }
        List<Integer> sorted = new ArrayList<>(meta.experienceYears);
        List<String> ranges = new ArrayList<>();
        int start = sorted.get(0);
        int prev = start;
        for (int i = 1; i < sorted.size(); i++) {
            int curr = sorted.get(i);
            if (curr == prev + 1) {
                prev = curr;
            } else {
                ranges.add(start == prev ? String.valueOf(start) : start + "–" + prev);
                start = curr;
                prev = curr;
            }
        }
        ranges.add(start == prev ? String.valueOf(start) : start + "–" + prev);
        return String.join(", ", ranges) + " yrs";
    }

    public ExtractionResult extractAllSectionsFromText(String rawPdfText, CanonicalIndex canonicalIndex) {
        String cleanedText = cleanPdfText(rawPdfText);
        List<SectionSpan> spans = findSectionSpans(cleanedText);

        List<String> matchedSectionNames = new ArrayList<>();
        Map<String, Integer> sectionCounts = new LinkedHashMap<>();
        Map<String, ExtractedMetadata> emailMetadata = new LinkedHashMap<>();

        for (int i = 0; i < spans.size(); i++) {
            SectionSpan span = spans.get(i);
            int colonIdx = span.header().indexOf(':');
            if (colonIdx <= 0 || colonIdx >= span.header().length() - 1) {
                continue;
            }
            int blockEnd = (i + 1 < spans.size()) ? spans.get(i + 1).startOffset() : cleanedText.length();
            String block = cleanedText.substring(span.startOffset(), blockEnd);

            int closeParen = findMatchingCloseParen(block);
            String conditionHeader = closeParen >= 0 ? block.substring(0, closeParen + 1) : span.header();

            String rawLocation = span.header().substring(0, colonIdx).trim();
            String rawRolePart = span.header().substring(colonIdx + 1).trim();
            int parenInRole = rawRolePart.indexOf('(');
            String rawRole = (parenInRole >= 0 ? rawRolePart.substring(0, parenInRole) : rawRolePart).trim();

            if (rawRole.length() < 2 || rawRole.matches("^\\d+$") || META_ROLE_PATTERN.matcher(rawRole).matches()) {
                continue;
            }

            String locationLabel = normalizeLocationLabel(rawLocation);
            String roleLabel = normalizeRoleLabel(rawRole, conditionHeader);

            String emailPart = closeParen >= 0 ? block.substring(closeParen + 1) : block.substring(span.header().length());
            List<HealedEmail> sectionEmails = extractAndHealSectionEmails(emailPart, canonicalIndex);
            if (sectionEmails.isEmpty()) {
                continue;
            }

            String shortTitle = locationLabel + " : " + roleLabel;
            matchedSectionNames.add(shortTitle);
            sectionCounts.merge(shortTitle, sectionEmails.size(), Integer::sum);

            for (HealedEmail he : sectionEmails) {
                if (canonicalIndex.boilerplateEmails.contains(he.email().toLowerCase(Locale.ROOT))) {
                    continue;
                }
                String lower = he.email().toLowerCase(Locale.ROOT);
                ExtractedMetadata meta = emailMetadata.computeIfAbsent(
                        lower, k -> new ExtractedMetadata(he.email(), he.originalEmail(), he.repaired()));
                if (he.repaired() && !meta.repaired) {
                    meta.repaired = true;
                    meta.originalEmail = he.originalEmail();
                }
                meta.locations.add(locationLabel);
                meta.categories.add(roleLabel);
            }
        }

        return new ExtractionResult(matchedSectionNames, sectionCounts, emailMetadata);
    }

    private String normalizeLocationLabel(String rawLocation) {
        String clean = rawLocation.replaceAll("(?i)\\s+jobs?$", "").trim();
        String lower = clean.toLowerCase(Locale.ROOT);
        if (lower.equals("india") || lower.equals("pan india")) return "Pan India";
        if (lower.equals("bengaluru") || lower.equals("bangalore")) return "Bengaluru";
        if (lower.equals("delhi ncr")) return "Delhi NCR";
        if (lower.equals("mumbai pune") || lower.equals("mumbai/pune")) return "Mumbai / Pune";
        if (lower.equals("remote wfh") || lower.equals("wfh")) return "Remote WFH";
        if (lower.equals("usa")) return "USA";
        if (lower.equals("uk")) return "UK";
        return clean;
    }

    private String normalizeRoleLabel(String rawRole, String conditionHeader) {
        String clean = rawRole.replaceAll("\\s+", " ").trim();
        // Fix duplicated word typos seen in job digests (e.g. "Fullstack developer Developer")
        clean = clean.replaceAll("(?i)\\bdeveloper\\s+developer\\b", "Developer");
        clean = clean.replaceAll("(?i)\\bengineer\\s+engineer\\b", "Engineer");
        if (clean.equalsIgnoreCase("Fullstack Developer")) {
            return conditionHeader.toLowerCase(Locale.ROOT).contains("java")
                    ? "Fullstack (Java)"
                    : "Fullstack Developer";
        }
        if (clean.equalsIgnoreCase("Java Backend Developer")) {
            return "Java Backend";
        }
        if (clean.equalsIgnoreCase("Others")) {
            return "Other Roles";
        }
        return clean;
    }

    private ExtractionResult extractAllEmailsFromDocument(CanonicalIndex canonicalIndex) {
        Map<String, ExtractedMetadata> emailMetadata = new LinkedHashMap<>();
        // Prefer exact mailto: URIs first (zero wrap corruption), then full cleaned sorted text
        for (String email : canonicalIndex.mailtoEmails.values()) {
            if (canonicalIndex.boilerplateEmails.contains(email.toLowerCase(Locale.ROOT))) {
                continue;
            }
            addAllModeEmail(emailMetadata, email, email, false);
        }
        for (String raw : emailParserService.extractUniqueEmails(canonicalIndex.cleanedFullSortedText)) {
            HealedEmail healed = healEmail(raw, canonicalIndex);
            if (canonicalIndex.boilerplateEmails.contains(healed.email().toLowerCase(Locale.ROOT))) {
                continue;
            }
            addAllModeEmail(emailMetadata, healed.email(), healed.originalEmail(), healed.repaired());
        }
        return new ExtractionResult(
                List.of("All Emails (Any PDF)"),
                Map.of("All Emails (Any PDF)", emailMetadata.size()),
                emailMetadata
        );
    }

    private void addAllModeEmail(
            Map<String, ExtractedMetadata> map,
            String email,
            String originalEmail,
            boolean repaired) {
        if (!emailParserService.isPlausibleEmail(email)) {
            return;
        }
        String lower = email.toLowerCase(Locale.ROOT);
        ExtractedMetadata meta = map.computeIfAbsent(lower, k -> new ExtractedMetadata(email, originalEmail, repaired));
        meta.locations.add("PDF Import");
    }

    private ExtractionResult extractByCategoryFromText(
            String rawPdfText,
            List<String> requestedCategories,
            CanonicalIndex canonicalIndex) {
        if (requestedCategories != null && requestedCategories.stream().anyMatch(CAT_ALL_ROLES::equalsIgnoreCase)) {
            return extractAllSectionsFromText(rawPdfText, canonicalIndex);
        }
        List<String> activeCategories = (requestedCategories == null || requestedCategories.isEmpty())
                ? DEFAULT_CATEGORIES
                : requestedCategories;

        String cleanedText = cleanPdfText(rawPdfText);
        List<SectionSpan> spans = findSectionSpans(cleanedText);

        List<String> matchedSectionNames = new ArrayList<>();
        Map<String, Integer> sectionCounts = new LinkedHashMap<>();
        Map<String, ExtractedMetadata> emailMetadata = new LinkedHashMap<>();

        for (int i = 0; i < spans.size(); i++) {
            SectionSpan span = spans.get(i);
            int blockEnd = (i + 1 < spans.size()) ? spans.get(i + 1).startOffset() : cleanedText.length();
            String block = cleanedText.substring(span.startOffset(), blockEnd);

            int closeParen = findMatchingCloseParen(block);
            String conditionHeader = closeParen >= 0 ? block.substring(0, closeParen + 1) : span.header();

            CategorySpec matchedSpec = findMatchingSpec(span.header(), conditionHeader, activeCategories);
            if (matchedSpec == null) {
                continue;
            }

            String emailPart = closeParen >= 0 ? block.substring(closeParen + 1) : block;
            List<HealedEmail> sectionEmails = extractAndHealSectionEmails(emailPart, canonicalIndex);
            String shortTitle = shortenHeaderTitle(span.header());
            matchedSectionNames.add(shortTitle);
            sectionCounts.put(shortTitle, sectionEmails.size());

            for (HealedEmail he : sectionEmails) {
                String lower = he.email().toLowerCase(Locale.ROOT);
                ExtractedMetadata meta = emailMetadata.computeIfAbsent(
                        lower, k -> new ExtractedMetadata(he.email(), he.originalEmail(), he.repaired()));
                if (he.repaired() && !meta.repaired) {
                    meta.repaired = true;
                    meta.originalEmail = he.originalEmail();
                }
                meta.locations.add(matchedSpec.locationLabel());
                meta.categories.add(matchedSpec.categoryLabel());
            }
        }

        return new ExtractionResult(matchedSectionNames, sectionCounts, emailMetadata);
    }

    private List<HealedEmail> extractAndHealSectionEmails(String emailPart, CanonicalIndex canonicalIndex) {
        Map<String, HealedEmail> results = new LinkedHashMap<>();
        // 1. Standard emails, repaired against canonical index (fixes .co -> .com, left-truncation, casing)
        for (String raw : emailParserService.extractUniqueEmails(emailPart)) {
            HealedEmail healed = healEmail(raw, canonicalIndex);
            results.putIfAbsent(healed.email().toLowerCase(Locale.ROOT), healed);
        }
        // 2. Broken trailing-hyphen fragments like "javed.m@e-" matched uniquely against canonical index
        if (!canonicalIndex.allCanonical.isEmpty()) {
            Matcher broken = BROKEN_AT_TOKEN_PATTERN.matcher(emailPart);
            while (broken.find()) {
                String fragment = broken.group(1).trim();
                String resolved = resolveByUniquePrefix(fragment.toLowerCase(Locale.ROOT), canonicalIndex);
                if (resolved != null && emailParserService.isPlausibleEmail(resolved)) {
                    results.putIfAbsent(resolved.toLowerCase(Locale.ROOT), new HealedEmail(resolved, fragment, true));
                }
            }
        }
        return new ArrayList<>(results.values());
    }

    private HealedEmail healEmail(String raw, CanonicalIndex index) {
        if (index == null || index.allCanonical.isEmpty()) {
            return new HealedEmail(raw, raw, false);
        }
        String lower = raw.toLowerCase(Locale.ROOT);
        // Already an exact verified mailto: link
        if (index.mailtoEmails.containsKey(lower)) {
            return new HealedEmail(index.mailtoEmails.get(lower), raw, false);
        }
        // Exact match in full sorted PDF text — still check for known truncated TLD (.co when .com exists)
        String repaired = resolveTruncatedDomain(lower, index);
        if (repaired != null) {
            return new HealedEmail(repaired, raw, true);
        }
        // Check left-truncated local part (e.g., "eni@gmail.com" -> "udaya.nannapaneni@gmail.com")
        // only when the shorter token is NOT present as a standalone word inside sorted full text
        String leftRepaired = resolveLeftTruncation(lower, index);
        if (leftRepaired != null) {
            return new HealedEmail(leftRepaired, raw, true);
        }
        if (index.allCanonical.containsKey(lower)) {
            return new HealedEmail(index.allCanonical.get(lower), raw, false);
        }
        return new HealedEmail(raw, raw, false);
    }

    private String resolveTruncatedDomain(String lower, CanonicalIndex index) {
        int atIdx = lower.lastIndexOf('@');
        if (atIdx < 0) return null;
        // Look in mailto: ground truth first, then full canonical set
        String fromMailto = findSingleDomainExtension(lower, index.mailtoEmails);
        if (fromMailto != null) {
            return fromMailto;
        }
        return findSingleDomainExtension(lower, index.allCanonical);
    }

    private String findSingleDomainExtension(String lower, Map<String, String> source) {
        String match = null;
        for (Map.Entry<String, String> entry : source.entrySet()) {
            String candidateLower = entry.getKey();
            if (candidateLower.length() <= lower.length() || !candidateLower.startsWith(lower)) {
                continue;
            }
            String suffix = candidateLower.substring(lower.length());
            if (suffix.length() > 24 || !suffix.matches("[a-z0-9.\\-]+")) {
                continue;
            }
            // Must be the same email continuing its domain/TLD (e.g., .co -> .com, .i -> .in, .co -> .co.in)
            if (match != null && !match.equalsIgnoreCase(entry.getValue())) {
                return null;
            }
            match = entry.getValue();
        }
        return match;
    }

    private String resolveByUniquePrefix(String fragmentLower, CanonicalIndex index) {
        String fromMailto = findSingleDomainExtension(fragmentLower, index.mailtoEmails);
        if (fromMailto != null) {
            return fromMailto;
        }
        return findSingleDomainExtension(fragmentLower, index.allCanonical);
    }

    private String resolveLeftTruncation(String lower, CanonicalIndex index) {
        // Only try if the short token never appears verbatim as a standalone email in sorted full text
        String standaloneRegex = "(?<![a-zA-Z0-9._%+\\-])" + Pattern.quote(lower) + "(?![a-zA-Z0-9.\\-])";
        if (Pattern.compile(standaloneRegex, Pattern.CASE_INSENSITIVE)
                .matcher(index.cleanedFullSortedText).find()) {
            return null;
        }
        String match = null;
        for (Map.Entry<String, String> entry : index.mailtoEmails.entrySet()) {
            String candidateLower = entry.getKey();
            if (candidateLower.length() > lower.length() && candidateLower.endsWith(lower)) {
                if (match != null && !match.equalsIgnoreCase(entry.getValue())) {
                    return null;
                }
                match = entry.getValue();
            }
        }
        return match;
    }

    private Set<String> collectBoilerplateEmails(String rawText) {
        Set<String> boilerplate = new HashSet<>();
        if (rawText == null || rawText.isBlank()) {
            return boilerplate;
        }
        for (String line : rawText.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("Shared by BIT Advisory")
                    || trimmed.startsWith("This document is for Subscribed Members")
                    || trimmed.startsWith("For exclusive Job Related")
                    || trimmed.startsWith("For exclusive job-related")
                    || trimmed.startsWith("Follow our")) {
                for (String e : emailParserService.extractUniqueEmails(trimmed)) {
                    boilerplate.add(e.toLowerCase(Locale.ROOT));
                }
            }
        }
        return boilerplate;
    }

    private int detectLastSummaryPage(PDDocument doc) throws IOException {
        int total = doc.getNumberOfPages();
        int scanCap = Math.min(total, 60);
        PDFTextStripper stripper = new PDFTextStripper();
        stripper.setSortByPosition(false);
        int lastSummary = 0;
        for (int p = 1; p <= scanCap; p++) {
            stripper.setStartPage(p);
            stripper.setEndPage(p);
            String pageText = stripper.getText(doc);
            if (pageText.contains("All Jobs containing")
                    || pageText.contains("All EmailIds")
                    || pageText.contains("No Pattern identified")
                    || SECTION_HEADER_PATTERN.matcher(pageText).find()) {
                lastSummary = p;
            } else if (lastSummary > 0 && p > lastSummary + 1) {
                break;
            }
        }
        return lastSummary;
    }

    private PdfPreviewResponse buildPreviewResponse(
            AppUser user,
            String fileName,
            String mode,
            ExtractionResult result) {
        String blockedDomains = smtpSettingsService.getOrCreateEntity(user).getBlockedDomains();
        List<PdfPreviewItem> items = new ArrayList<>();
        int newCount = 0;
        int duplicateCount = 0;
        int blockedCount = 0;
        int repairedCount = 0;

        for (ExtractedMetadata meta : result.emailMetadata.values()) {
            String state;
            if (emailParserService.isBlockedEmail(meta.email, blockedDomains, user)) {
                state = "BLOCKED";
                blockedCount++;
            } else if (user != null && contactRepo.existsByUserIdAndEmailIgnoreCase(user.getId(), meta.email)) {
                state = "DUPLICATE";
                duplicateCount++;
            } else {
                state = "NEW";
                newCount++;
            }
            if (meta.repaired) {
                repairedCount++;
            }
            String expLabel = formatExperienceLabel(meta);
            Integer expMin = meta.experienceYears.isEmpty() ? (meta.fresherFriendly ? 0 : null) : meta.experienceYears.first();
            Integer expMax = meta.experienceYears.isEmpty() ? (meta.fresherFriendly ? 1 : null) : meta.experienceYears.last();
            String suggested = emailParserService.suggestTypoFix(meta.email);
            items.add(new PdfPreviewItem(
                    meta.email,
                    meta.originalEmail,
                    meta.repaired,
                    emailParserService.inferFirstName(meta.email),
                    emailParserService.inferCompanyName(meta.email),
                    String.join(", ", meta.locations),
                    String.join(", ", meta.categories),
                    expLabel,
                    expMin,
                    expMax,
                    suggested,
                    state
            ));
        }

        return new PdfPreviewResponse(
                fileName,
                mode,
                result.matchedSectionNames,
                result.sectionCounts,
                items.size(),
                newCount,
                duplicateCount,
                blockedCount,
                repairedCount,
                items
        );
    }

    private PdfImportResponse persistExtractionResult(AppUser user, String fileName, ExtractionResult result) {
        String blockedDomains = smtpSettingsService.getOrCreateEntity(user).getBlockedDomains();
        List<RecruiterContact> added = new ArrayList<>();
        int duplicates = 0;
        int blocked = 0;
        LocalDate importDate = LocalDate.now(ZoneId.of("Asia/Kolkata"));

        for (ExtractedMetadata meta : result.emailMetadata.values()) {
            if (emailParserService.isBlockedEmail(meta.email, blockedDomains, user)) {
                blocked++;
                continue;
            }
            Optional<RecruiterContact> existingOpt = user != null
                    ? contactRepo.findByUserIdAndEmailIgnoreCase(user.getId(), meta.email)
                    : Optional.empty();
            if (existingOpt.isPresent()) {
                mergeExistingTagsIfNeeded(existingOpt.get(), meta.locations, meta.categories, formatExperienceLabel(meta), importDate);
                duplicates++;
                continue;
            }
            RecruiterContact contact = emailParserService.buildContactFromEmail(meta.email);
            contact.setUser(user);
            contact.setLocation(String.join(", ", meta.locations));
            contact.setJobCategory(String.join(", ", meta.categories));
            contact.setExperience(formatExperienceLabel(meta));
            contact.setDatewiseimport(importDate);
            try {
                added.add(contactRepo.save(contact));
            } catch (DataIntegrityViolationException ex) {
                duplicates++;
            }
        }

        return new PdfImportResponse(
                fileName,
                result.matchedSectionNames,
                result.sectionCounts,
                result.emailMetadata.size(),
                added.size(),
                duplicates,
                blocked,
                added
        );
    }

    private void mergeExistingTagsIfNeeded(
            RecruiterContact existing,
            Set<String> newLocations,
            Set<String> newCategories,
            String newExperience,
            LocalDate importDate) {
        String mergedLoc = newLocations.isEmpty() ? existing.getLocation() : mergeTags(existing.getLocation(), newLocations);
        String mergedCat = newCategories.isEmpty() ? existing.getJobCategory() : mergeTags(existing.getJobCategory(), newCategories);
        String nextExp = (newExperience != null && !newExperience.isBlank()
                && (existing.getExperience() == null || existing.getExperience().isBlank()))
                ? newExperience
                : existing.getExperience();
        boolean needsDateBackfill = existing.getDatewiseimport() == null;
        if (!Objects.equals(existing.getLocation(), mergedLoc)
                || !Objects.equals(existing.getJobCategory(), mergedCat)
                || !Objects.equals(existing.getExperience(), nextExp)
                || needsDateBackfill) {
            existing.setLocation(mergedLoc);
            existing.setJobCategory(mergedCat);
            existing.setExperience(nextExp);
            if (needsDateBackfill) {
                existing.setDatewiseimport(importDate);
            }
            contactRepo.save(existing);
        }
    }

    private String validateAndArchivePdf(AppUser user, MultipartFile file) throws IOException {
        return validateAndSavePdfToDir(resolveUserPdfDir(user), file);
    }

    private Path resolveFolderPdfTarget(AppUser user, String fileName) {
        if (fileName == null || fileName.isBlank()) {
            throw new IllegalArgumentException("Please specify a PDF file name.");
        }
        Path userDir = resolveUserPdfDir(user);
        Path target = userDir.resolve(Paths.get(fileName).getFileName().toString()).normalize();
        if (!target.startsWith(userDir) || !Files.exists(target) || !Files.isRegularFile(target)) {
            throw new IllegalArgumentException("PDF file not found: " + fileName);
        }
        return target;
    }

    private Path resolveUserPdfDir(AppUser user) {
        if (user == null || user.getId() == null || user.getId() == 1L) {
            return pdfDaysDir;
        }
        return pdfDaysDir.resolve("user-" + user.getId()).normalize();
    }

    private String normalizeMode(String mode) {
        if (mode == null || mode.isBlank() || MODE_AUTO_DETECT.equalsIgnoreCase(mode.trim())) {
            return MODE_AUTO_DETECT;
        }
        if (MODE_ALL_EMAILS.equalsIgnoreCase(mode.trim())) {
            return MODE_ALL_EMAILS;
        }
        return MODE_CATEGORY;
    }

    private Set<String> splitCsvTags(String csv) {
        Set<String> tags = new LinkedHashSet<>();
        if (csv != null && !csv.isBlank()) {
            for (String t : csv.split(",")) {
                String clean = t.trim();
                if (!clean.isEmpty()) {
                    tags.add(clean);
                }
            }
        }
        return tags;
    }

    private CategorySpec findMatchingSpec(String header, String conditionHeader, List<String> activeCategories) {
        for (String key : activeCategories) {
            CategorySpec spec = CATEGORY_SPECS.get(key);
            if (spec != null && spec.headerPattern().matcher(header).find()) {
                if (!spec.requireJavaInCondition()
                        || conditionHeader.toLowerCase(Locale.ROOT).contains("java")) {
                    return spec;
                }
            }
        }
        return null;
    }

    private String mergeTags(String existingCsv, Set<String> newTags) {
        Set<String> merged = new LinkedHashSet<>();
        if (existingCsv != null && !existingCsv.isBlank()) {
            for (String token : existingCsv.split(",")) {
                String t = token.trim();
                if (!t.isEmpty() && !t.equalsIgnoreCase("Sample Sheet") && !t.equalsIgnoreCase("Manual")) {
                    merged.add(t);
                }
            }
        }
        merged.addAll(newTags);
        return String.join(", ", merged);
    }

    private String cleanPdfText(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        String[] lines = raw.split("\\r?\\n");
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.startsWith("Shared by BIT Advisory")
                    || trimmed.startsWith("This document is for Subscribed Members")
                    || trimmed.startsWith("For exclusive Job Related")
                    || trimmed.startsWith("For exclusive job-related")
                    || trimmed.startsWith("Follow our")
                    || trimmed.matches("\\d{1,3}")) {
                continue;
            }
            sb.append(line).append('\n');
        }
        String text = sb.toString();
        text = text.replaceAll("-\\s*\\r?\\n\\s*", "-");
        text = text.replaceAll("@\\s+", "@");
        text = text.replaceAll("([a-zA-Z0-9._%+\\-])\\r?\\n\\s*@", "$1@");
        text = text.replaceAll("(@[a-zA-Z0-9.\\-]+\\.)\\r?\\n\\s*([a-zA-Z]{2,})", "$1$2");
        return text;
    }

    private int findMatchingCloseParen(String text) {
        int open = text.indexOf('(');
        if (open < 0) {
            return -1;
        }
        int depth = 0;
        for (int i = open; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '(') {
                depth++;
            } else if (ch == ')') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return text.indexOf(')', open + 1);
    }

    private List<SectionSpan> findSectionSpans(String text) {
        List<SectionSpan> spans = new ArrayList<>();
        Matcher matcher = SECTION_HEADER_PATTERN.matcher(text);
        while (matcher.find()) {
            spans.add(new SectionSpan(matcher.group(1).trim(), matcher.start()));
        }
        return spans;
    }

    private String shortenHeaderTitle(String header) {
        int paren = header.indexOf('(');
        return (paren > 0 ? header.substring(0, paren) : header).trim();
    }

    public record ExtractionResult(
            List<String> matchedSectionNames,
            Map<String, Integer> sectionCounts,
            Map<String, ExtractedMetadata> emailMetadata
    ) {
    }

    private record CanonicalIndex(
            Map<String, String> mailtoEmails,
            Map<String, String> allCanonical,
            String cleanedFullSortedText,
            Set<String> boilerplateEmails
    ) {
        static CanonicalIndex empty() {
            return new CanonicalIndex(Map.of(), Map.of(), "", Set.of());
        }
    }

    private record HealedEmail(String email, String originalEmail, boolean repaired) {
    }

    private record CategorySpec(
            Pattern headerPattern,
            String locationLabel,
            String categoryLabel,
            boolean requireJavaInCondition) {
    }

    private record SectionSpan(String header, int startOffset) {
    }

    private record PositionedRun(float x, float maxX, float y, String text) {
    }

    private record ExpBlock(float yCenter, Set<Integer> years) {
    }

    private record EmailAnchor(String email, float yCenter, boolean fromRawMailto) {
    }

    private record PageSnapshot(
            int pageNum,
            float pageHeight,
            List<PositionedRun> runs,
            List<EmailAnchor> mailtoAnchors,
            String bannerLoc
    ) {
    }

    public static class DiskCachedExtraction {
        public List<String> matchedSectionNames;
        public Map<String, Integer> sectionCounts;
        public List<DiskCachedItem> items;

        public DiskCachedExtraction() {}

        public DiskCachedExtraction(List<String> matchedSectionNames, Map<String, Integer> sectionCounts, List<DiskCachedItem> items) {
            this.matchedSectionNames = matchedSectionNames;
            this.sectionCounts = sectionCounts;
            this.items = items;
        }
    }

    public static class DiskCachedItem {
        public String email;
        public String originalEmail;
        public boolean repaired;
        public boolean fresherFriendly;
        public List<String> locations;
        public List<String> categories;
        public List<Integer> experienceYears;

        public DiskCachedItem() {}

        public DiskCachedItem(String email, String originalEmail, boolean repaired, boolean fresherFriendly,
                              List<String> locations, List<String> categories, List<Integer> experienceYears) {
            this.email = email;
            this.originalEmail = originalEmail;
            this.repaired = repaired;
            this.fresherFriendly = fresherFriendly;
            this.locations = locations;
            this.categories = categories;
            this.experienceYears = experienceYears;
        }
    }

    private record SinglePassScan(
            CanonicalIndex canonicalIndex,
            int lastSummaryPage,
            List<PageSnapshot> pageSnapshots
    ) {
    }

    public static class ExtractedMetadata {
        public String email;
        public String originalEmail;
        public boolean repaired;
        public boolean fresherFriendly;
        public final Set<String> locations = new LinkedHashSet<>();
        public final Set<String> categories = new LinkedHashSet<>();
        public final TreeSet<Integer> experienceYears = new TreeSet<>();

        ExtractedMetadata(String email, String originalEmail, boolean repaired) {
            this.email = email;
            this.originalEmail = originalEmail;
            this.repaired = repaired;
        }
    }
}
