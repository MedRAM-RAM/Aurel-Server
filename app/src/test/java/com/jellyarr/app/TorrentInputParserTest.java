package com.jellyarr.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.util.Arrays;
import org.junit.Test;

public class TorrentInputParserTest {

    @Test
    public void convertsHexAndBase32HashesToMagnetUris() {
        String hex = "0123456789abcdef0123456789abcdef01234567";
        String base32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
        assertEquals("magnet:?xt=urn:btih:" + hex, TorrentInputParser.parseLines(hex).get(0));
        assertEquals("magnet:?xt=urn:btih:" + base32, TorrentInputParser.parseLines(base32).get(0));
    }

    @Test
    public void acceptsValidBtihAndBtmhMagnets() {
        assertEquals(1, TorrentInputParser.parseLines(
                "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567&dn=Movie").size());
        assertEquals(1, TorrentInputParser.parseLines(
                "magnet:?xt=urn:btmh:1220" + repeat('a', 64)).size());
    }

    @Test
    public void acceptsHttpAndHttpsTorrentUrls() {
        assertEquals(Arrays.asList("https://example.org/movie.torrent", "http://example.org/file"),
                TorrentInputParser.parseLines("https://example.org/movie.torrent\nhttp://example.org/file"));
    }

    @Test
    public void removesDuplicatesWithoutReordering() {
        assertEquals(Arrays.asList("https://example.org/a.torrent", "https://example.org/b.torrent"),
                TorrentInputParser.parseLines("https://example.org/a.torrent\nhttps://example.org/b.torrent\nhttps://EXAMPLE.org/a.torrent"));
    }

    @Test
    public void doesNotCollapseCaseSensitiveUrlPaths() {
        assertEquals(2, TorrentInputParser.parseLines(
                "https://example.org/Movie.torrent\\nhttps://example.org/movie.torrent").size());
    }

    @Test
    public void rejectsMalformedHashesAndUnsupportedSchemes() {
        assertThrows(IllegalArgumentException.class, () -> TorrentInputParser.parseLines("not-a-hash"));
        assertThrows(IllegalArgumentException.class, () -> TorrentInputParser.parseLines("ftp://example.org/file.torrent"));
        assertThrows(IllegalArgumentException.class, () -> TorrentInputParser.parseLines("https:///missing-host"));
        assertThrows(IllegalArgumentException.class, () -> TorrentInputParser.parseLines("magnet:?dn=missing-xt"));
    }

    @Test
    public void rejectsBlankInput() {
        assertThrows(IllegalArgumentException.class, () -> TorrentInputParser.parseLines(" \n "));
    }

    private static String repeat(char c, int count) {
        char[] chars = new char[count];
        Arrays.fill(chars, c);
        return new String(chars);
    }
}
