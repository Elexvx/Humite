package com.elexvx.humite.ingestion.upload;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpHeaders;
import java.net.http.HttpResponse;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class MetadataEnrichmentHttpSafetyTest {
    private static final int MAX_RESPONSE_BYTES = 2 * 1024 * 1024;

    @Test
    void acceptsOnlyHttpsRequestsToFixedBibliographyHosts() {
        assertEquals(URI.create("https://openlibrary.org/search.json?q=example"),
                MetadataEnrichmentService.validateProviderUri("https://openlibrary.org/search.json?q=example"));
        assertThrows(IllegalArgumentException.class, () ->
                MetadataEnrichmentService.validateProviderUri("https://www.googleapis.com/books/v1/volumes?q=example"));
        assertThrows(IllegalArgumentException.class, () ->
                MetadataEnrichmentService.validateProviderUri("https://openlibrary.org.attacker.example/search.json"));
        assertThrows(IllegalArgumentException.class, () ->
                MetadataEnrichmentService.validateProviderUri("http://openlibrary.org/search.json"));
        assertThrows(IllegalArgumentException.class, () ->
                MetadataEnrichmentService.validateProviderUri("https://user@openlibrary.org/search.json"));
        assertThrows(IllegalArgumentException.class, () ->
                MetadataEnrichmentService.validateProviderUri("https://openlibrary.org:444/search.json"));
    }

    @Test
    void rejectsRedirectsAndBoundsBothDeclaredAndStreamingResponseSizes() throws Exception {
        URI requestUri = URI.create("https://openlibrary.org/search.json?q=example");
        var json = new JsonMapper();

        HttpResponse<InputStream> redirect = response(302, requestUri,
                new ByteArrayInputStream(new byte[0]), OptionalLong.empty());
        assertThrows(IllegalStateException.class, () ->
                MetadataEnrichmentService.readJsonResponse(requestUri, redirect, json));
        HttpResponse<InputStream> followedRedirect = response(200, URI.create("https://openlibrary.org/other"),
                new ByteArrayInputStream("{}".getBytes(java.nio.charset.StandardCharsets.UTF_8)), OptionalLong.of(2));
        assertThrows(IllegalStateException.class, () ->
                MetadataEnrichmentService.readJsonResponse(requestUri, followedRedirect, json));

        HttpResponse<InputStream> oversizedHeader = response(200, requestUri,
                new ByteArrayInputStream(new byte[0]), OptionalLong.of(MAX_RESPONSE_BYTES + 1L));
        assertThrows(IllegalStateException.class, () ->
                MetadataEnrichmentService.readJsonResponse(requestUri, oversizedHeader, json));

        byte[] atLimit = MetadataEnrichmentService.readBounded(new ByteArrayInputStream(new byte[MAX_RESPONSE_BYTES]));
        assertEquals(MAX_RESPONSE_BYTES, atLimit.length);
        assertThrows(java.io.IOException.class, () -> MetadataEnrichmentService.readBounded(
                new ByteArrayInputStream(new byte[MAX_RESPONSE_BYTES + 1])));
    }

    @Test
    void downloadCoverStreamsBoundedBytesAndRejectsOversizedOrSvgPayloads() throws Exception {
        URI coverUri = URI.create("https://covers.openlibrary.org/b/id/12345-L.jpg");
        var candidate = new BookUploadModels.MetadataCandidate(
                "/books/OL1M", BookUploadModels.MetadataSource.OPEN_LIBRARY, "Open Library",
                "Book", null, java.util.List.of("Author"), null, null, null, null, java.util.List.of(),
                coverUri.toString(), null, null, false, null, null, null);

        java.net.http.HttpClient http = mock(java.net.http.HttpClient.class);
        var service = new MetadataEnrichmentService(null, null, null, new JsonMapper(), null, null, http, null, null);

        byte[] validJpeg = new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x01, 0x02};
        HttpResponse<InputStream> okRes = coverResponse(200, coverUri, "image/jpeg",
                new ByteArrayInputStream(validJpeg), OptionalLong.of(validJpeg.length));
        when(http.send(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<InputStream>>any()))
                .thenReturn(okRes);
        assertEquals(validJpeg.length, service.downloadCover(candidate, 16).length);

        HttpResponse<InputStream> oversizedStreamRes = coverResponse(200, coverUri, "image/jpeg",
                new ByteArrayInputStream(new byte[32]), OptionalLong.empty());
        when(http.send(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<InputStream>>any()))
                .thenReturn(oversizedStreamRes);
        assertThrows(IllegalArgumentException.class, () -> service.downloadCover(candidate, 16));

        HttpResponse<InputStream> svgRes = coverResponse(200, coverUri, "image/svg+xml",
                new ByteArrayInputStream("<svg/>".getBytes(java.nio.charset.StandardCharsets.UTF_8)), OptionalLong.of(6));
        when(http.send(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<InputStream>>any()))
                .thenReturn(svgRes);
        assertThrows(IllegalArgumentException.class, () -> service.downloadCover(candidate, 64));
    }

    @SuppressWarnings("unchecked")
    private HttpResponse<InputStream> response(int status, URI uri, InputStream body, OptionalLong contentLength) {
        return coverResponse(status, uri, "application/json", body, contentLength);
    }

    @SuppressWarnings("unchecked")
    private HttpResponse<InputStream> coverResponse(
            int status, URI uri, String contentType, InputStream body, OptionalLong contentLength) {
        HttpResponse<InputStream> response = mock(HttpResponse.class);
        HttpHeaders headers = mock(HttpHeaders.class);
        when(response.statusCode()).thenReturn(status);
        when(response.uri()).thenReturn(uri);
        when(response.body()).thenReturn(body);
        when(response.headers()).thenReturn(headers);
        when(headers.firstValueAsLong("content-length")).thenReturn(contentLength);
        when(headers.firstValue("content-type")).thenReturn(java.util.Optional.ofNullable(contentType));
        return response;
    }
}
