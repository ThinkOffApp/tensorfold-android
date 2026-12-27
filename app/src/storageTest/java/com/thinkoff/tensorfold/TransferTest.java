package com.thinkoff.tensorfold;

import static org.junit.Assert.*;
import java.io.*;
import java.net.*;
import java.nio.file.Files;
import java.util.*;
import org.junit.*;

public class TransferTest {
    @Rule public final org.junit.rules.TemporaryFolder tmp = new org.junit.rules.TemporaryFolder();
    private File part;

    @Before public void partial() throws Exception {
        part = tmp.newFile("transfer.part");
        Files.write(part.toPath(), new byte[]{1,2});
    }

    private HttpURLConnection reply(int code, String range, byte... bytes) throws IOException {
        return new HttpURLConnection(new URL("https://example.invalid/fixture")) {
            public void connect() {}
            public void disconnect() {}
            public boolean usingProxy() { return false; }
            public int getResponseCode() { return code; }
            public String getHeaderField(String name) { return range; }
            public InputStream getInputStream() { return new ByteArrayInputStream(bytes); }
        };
    }

    @Test public void validateRangeBeforeWriting() throws Exception {
        for (String header : new String[]{null,"bytes 1-3/4","bytes 2-3/5","bytes 2-2/4"}) {
            try {
                ShardTransfer.receive(n -> reply(206, header, new byte[]{3,4}), part, 4, ()->false, n->{});
                fail("Bad Content-Range");
            } catch (IOException expected) { assertArrayEquals(new byte[]{1,2}, Files.readAllBytes(part.toPath())); }
        }
        ShardTransfer.receive(n -> reply(206,"bytes 2-3/4", new byte[]{3,4}),part,4,()->false,n->{});
        assertArrayEquals(new byte[]{1,2,3,4}, Files.readAllBytes(part.toPath()));
    }

    @Test public void rangeIgnoredOrUnsatisfiable() throws Exception {
        for (int status : new int[]{200,416}) {
            Files.write(part.toPath(), new byte[]{7,8});
            List<Long> offsets = new ArrayList<>();
            ShardTransfer.receive(n -> {
                offsets.add(n);
                return reply(n==0 ? 200 : status, null, new byte[]{1,2,3,4});
            },part,4,()->false,n->{});
            assertEquals(status==200 ? Arrays.asList(2L) : Arrays.asList(2L,0L), offsets);
            assertArrayEquals(new byte[]{1,2,3,4},Files.readAllBytes(part.toPath()));
        }
    }

    @Test public void truncatedAndOversizedResponsesNeverPublish() throws Exception {
        for (int size : new int[]{3,5}) {
            try {
                ShardTransfer.receive(n -> reply(200,null,new byte[size]),part,4,()->false,n->{});
                fail("Wrong size");
            } catch (IOException expected) { assertTrue(part.length() < 4); }
        }
        ShardTransfer.receive(n -> { throw new AssertionError("Contacted after cancellation"); },
                part,4,()->true,n->{});
    }

    @Test public void countPartialOnlyOnceAndRejectOversize() throws Exception {
        File dir = tmp.newFolder("model");
        String hash = String.join("", Collections.nCopies(64,"a"));
        ModelDownloader.Manifest m = StorageContractTest.manifest(
                new ModelDownloader.ManifestFile("model-a.safetensors",100,hash),
                new ModelDownloader.ManifestFile("model-b.safetensors",100,hash));
        File p = ModelStore.part(ModelStore.objectFile(dir,hash,100));
        assertTrue(p.getParentFile().mkdirs());
        Files.write(p.toPath(),new byte[31]);
        assertEquals(69,ModelDownloader.missingBytes(dir,ModelSpec.QWEN4,m));
        Files.write(p.toPath(),new byte[101]);
        assertEquals(100,ModelDownloader.missingBytes(dir,ModelSpec.QWEN4,m));
        long threshold = (1L << 30) + 100;
        assertTrue(ModelDownloader.insufficient(threshold-1,100));
        assertFalse(ModelDownloader.insufficient(threshold,100));
        assertFalse(ModelDownloader.insufficient(threshold+1,100));
        assertFalse(ModelDownloader.insufficient(-1,100));
    }
}
