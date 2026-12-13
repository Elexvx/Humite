package com.elexvx.humite.ingestion;

import static org.assertj.core.api.Assertions.assertThat;

import com.elexvx.humite.catalog.BookFormat;
import com.elexvx.humite.filemanagement.FileInspector;
import com.elexvx.humite.filemanagement.infrastructure.BookTextSampler;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MultiFormatBookParserTest {
    private final FileInspector inspector = new FileInspector();
    private final BookMetadataExtractor extractor = new BookMetadataExtractor();
    private final BookTextSampler sampler = new BookTextSampler();

    @Test
    void recognizesSupportedFormatsIncludingKindleAndArchiveFormats() {
        assertThat(BookFormat.fromFilename("demo.epub")).contains(BookFormat.EPUB);
        assertThat(BookFormat.fromFilename("demo.PDF")).contains(BookFormat.PDF);
        assertThat(BookFormat.fromFilename("kindle.mobi")).contains(BookFormat.MOBI);
        assertThat(BookFormat.fromFilename("kindle.azw")).contains(BookFormat.AZW);
        assertThat(BookFormat.fromFilename("kindle.azw3")).contains(BookFormat.AZW3);
        assertThat(BookFormat.fromFilename("kindle.kfx")).contains(BookFormat.KFX);
        assertThat(BookFormat.fromFilename("story.fb2")).contains(BookFormat.FB2);
        assertThat(BookFormat.fromFilename("notes.txt")).contains(BookFormat.TXT);
        assertThat(BookFormat.fromFilename("comic.cbz")).contains(BookFormat.CBZ);
        assertThat(BookFormat.fromFilename("scan.djvu")).contains(BookFormat.DJVU);
        assertThat(BookFormat.fromFilename("archive.zip")).isEmpty();
    }

    @Test
    void parsesMobiAndAzw3BinaryWithExthMetadataCoverAndText(@TempDir Path root) throws Exception {
        Path mobi = root.resolve("sample.azw3");
        byte[] jpegCover = new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10, 'J', 'F', 'I', 'F', 0x00, 0x01};
        byte[] largeCover = new byte[600];
        System.arraycopy(jpegCover, 0, largeCover, 0, jpegCover.length);
        Files.write(mobi, buildSyntheticMobi("Dune", "Frank Herbert", "Spice world.", "<html><body><p>Fear is the mind-killer.</p></body></html>", largeCover, 0));

        var inspection = inspector.inspect(mobi, BookFormat.AZW3);
        assertThat(inspection.parseable()).isTrue();
        assertThat(inspection.encrypted()).isFalse();

        ExtractedBook extracted = extractor.extract(mobi, BookFormat.AZW3, root, "sha256:azw3");
        assertThat(extracted.title()).isEqualTo("Dune");
        assertThat(extracted.authors()).containsExactly("Frank Herbert");
        assertThat(extracted.description()).contains("Spice world");
        assertThat(extracted.coverCacheKey()).isNotNull();
        assertThat(Files.exists(root.resolve(extracted.coverCacheKey()))).isTrue();
        assertThat(sampler.sample(mobi, BookFormat.AZW3).passages().getFirst().text()).contains("Fear is the mind-killer.");

        Path encryptedMobi = root.resolve("drm.mobi");
        Files.write(encryptedMobi, buildSyntheticMobi("Locked", "Author", "Desc", "Text", largeCover, 2));
        var drmInspection = inspector.inspect(encryptedMobi, BookFormat.MOBI);
        assertThat(drmInspection.parseable()).isTrue();
        assertThat(drmInspection.drmProtected()).isTrue();
    }

    @Test
    void parsesFb2TxtCbzKfxAndDjvuFiles(@TempDir Path root) throws Exception {
        byte[] fakePng = new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 1};
        String fb2Xml = """
                <?xml version="1.0" encoding="utf-8"?>
                <FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0" xmlns:l="http://www.w3.org/1999/xlink">
                  <description>
                    <title-info>
                      <genre>fiction</genre>
                      <author><first-name>Lu</first-name><last-name>Xun</last-name></author>
                      <book-title>Call to Arms</book-title>
                      <annotation><p>Short stories collection</p></annotation>
                      <coverpage><image l:href="#cover.png"/></coverpage>
                      <lang>zh</lang>
                    </title-info>
                  </description>
                  <body><section><title><p>Chapter 1</p></title><p>Hello Humite FB2 reader.</p></section></body>
                  <binary id="cover.png" content-type="image/png">%s</binary>
                </FictionBook>
                """.formatted(Base64.getEncoder().encodeToString(fakePng));
        Path fb2 = root.resolve("call.fb2");
        Files.writeString(fb2, fb2Xml, StandardCharsets.UTF_8);
        assertThat(inspector.inspect(fb2, BookFormat.FB2).parseable()).isTrue();
        ExtractedBook fb2Meta = extractor.extract(fb2, BookFormat.FB2, root, "sha256:fb2");
        assertThat(fb2Meta.title()).isEqualTo("Call to Arms");
        assertThat(fb2Meta.authors()).containsExactly("Lu Xun");
        assertThat(fb2Meta.coverCacheKey()).endsWith(".png");

        Path txt = root.resolve("红楼梦 - 曹雪芹.txt");
        Files.writeString(txt, "甄士隐梦幻识通灵", StandardCharsets.UTF_8);
        assertThat(inspector.inspect(txt, BookFormat.TXT).parseable()).isTrue();
        ExtractedBook txtMeta = extractor.extract(txt, BookFormat.TXT, root, "sha256:txt");
        assertThat(txtMeta.title()).isEqualTo("红楼梦");
        assertThat(txtMeta.authors()).containsExactly("曹雪芹");
        assertThat(txtMeta.wordCount()).isPositive();

        Path cbz = root.resolve("manga.cbz");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(cbz))) {
            zos.putNextEntry(new ZipEntry("001.png"));
            zos.write(fakePng);
            zos.closeEntry();
        }
        assertThat(inspector.inspect(cbz, BookFormat.CBZ).parseable()).isTrue();
        assertThat(extractor.extract(cbz, BookFormat.CBZ, root, "sha256:cbz").pageCount()).isEqualTo(1);

        Path kfx = root.resolve("sample.kfx");
        Files.write(kfx, new byte[] {(byte) 0xEA, (byte) 0xDF, '$', 'I', 'O', 'N', 0, 1, 2});
        assertThat(inspector.inspect(kfx, BookFormat.KFX).parseable()).isTrue();

        Path djvu = root.resolve("scan.djvu");
        Files.write(djvu, "AT&TFORM0001DJVU".getBytes(StandardCharsets.US_ASCII));
        assertThat(inspector.inspect(djvu, BookFormat.DJVU).parseable()).isTrue();
    }

    private static byte[] buildSyntheticMobi(String title, String author, String description,
                                             String textHtml, byte[] cover, int encryptionType) throws Exception {
        byte[] textBytes = textHtml.getBytes(StandardCharsets.UTF_8);
        byte[] authorBytes = author.getBytes(StandardCharsets.UTF_8);
        byte[] descBytes = description.getBytes(StandardCharsets.UTF_8);
        byte[] titleBytes = title.getBytes(StandardCharsets.UTF_8);

        ByteArrayOutputStream exth = new ByteArrayOutputStream();
        DataOutputStream exthOut = new DataOutputStream(exth);
        exthOut.write("EXTH".getBytes(StandardCharsets.US_ASCII));
        int exthTotalLen = 12 + (8 + authorBytes.length) + (8 + descBytes.length) + (8 + 4);
        exthOut.writeInt(exthTotalLen);
        exthOut.writeInt(3);
        exthOut.writeInt(100);
        exthOut.writeInt(8 + authorBytes.length);
        exthOut.write(authorBytes);
        exthOut.writeInt(103);
        exthOut.writeInt(8 + descBytes.length);
        exthOut.write(descBytes);
        exthOut.writeInt(201);
        exthOut.writeInt(12);
        exthOut.writeInt(0);

        int mobiHeaderLen = 232;
        int fullNameOffset = 16 + mobiHeaderLen + exth.size();
        ByteArrayOutputStream rec0 = new ByteArrayOutputStream();
        DataOutputStream r0 = new DataOutputStream(rec0);
        r0.writeShort(1); // uncompressed
        r0.writeShort(0);
        r0.writeInt(textBytes.length);
        r0.writeShort(1); // 1 text record
        r0.writeShort(4096);
        r0.writeShort(encryptionType);
        r0.writeShort(0);

        byte[] mobiHeader = new byte[mobiHeaderLen];
        System.arraycopy("MOBI".getBytes(StandardCharsets.US_ASCII), 0, mobiHeader, 0, 4);
        writeInt(mobiHeader, 4, mobiHeaderLen);
        writeInt(mobiHeader, 12, 65001); // UTF-8
        writeInt(mobiHeader, 68, fullNameOffset);
        writeInt(mobiHeader, 72, titleBytes.length);
        writeInt(mobiHeader, 92, 2); // first image record index
        writeInt(mobiHeader, 112, 0x40); // EXTH flag
        r0.write(mobiHeader);
        r0.write(exth.toByteArray());
        r0.write(titleBytes);

        byte[] rec0Bytes = rec0.toByteArray();
        int numRecords = 3;
        int headerSize = 78 + numRecords * 8;
        int off0 = headerSize;
        int off1 = off0 + rec0Bytes.length;
        int off2 = off1 + textBytes.length;

        ByteArrayOutputStream file = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(file);
        byte[] pdbHeader = new byte[78];
        System.arraycopy(titleBytes, 0, pdbHeader, 0, Math.min(31, titleBytes.length));
        System.arraycopy("BOOKMOBI".getBytes(StandardCharsets.US_ASCII), 0, pdbHeader, 60, 8);
        pdbHeader[76] = 0;
        pdbHeader[77] = (byte) numRecords;
        out.write(pdbHeader);
        out.writeInt(off0); out.writeInt(0);
        out.writeInt(off1); out.writeInt(0);
        out.writeInt(off2); out.writeInt(0);
        out.write(rec0Bytes);
        out.write(textBytes);
        out.write(cover);
        return file.toByteArray();
    }

    private static void writeInt(byte[] buf, int offset, int val) {
        buf[offset] = (byte) (val >>> 24);
        buf[offset + 1] = (byte) (val >>> 16);
        buf[offset + 2] = (byte) (val >>> 8);
        buf[offset + 3] = (byte) val;
    }
}
