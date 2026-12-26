package com.thinkoff.tensorfold;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Assert;
import org.junit.Test;

public class LabChartsTest {
    @Test
    public void rendersFromLabSnippet() throws Exception {
        String sample = ""
            + "QUICK27 {\"id\":0,\"group\":\"fact\",\"arm\":0,\"right\":true,\"ms\":1000}\n"
            + "QUICK27 {\"id\":0,\"group\":\"fact\",\"arm\":2,\"right\":true,\"ms\":100}\n"
            + "WORK28 {\"group\":\"shell\",\"id\":0,\"arm\":0,\"status\":\"pass\",\"ms\":10000,\"steps\":["
            + "{\"ms\":4000},{\"ms\":3000},{\"ms\":3000}]}\n"
            + "WORK28 {\"group\":\"shell\",\"id\":0,\"arm\":2,\"status\":\"pass\",\"ms\":1000,\"steps\":["
            + "{\"ms\":1},{\"ms\":900},{\"ms\":1}]}\n"
            + "Finished pass=beta31\nStructural failures: 0\n";
        LabCharts.Metrics m = LabCharts.parse(sample);
        Assert.assertTrue(m.finished);
        String html = LabCharts.render(m);
        Assert.assertTrue(html.contains("Development lab"));
        Assert.assertTrue(html.contains("Fork optimized"));
        File dir = Files.createTempDirectory("lf-charts").toFile();
        File lab = new File(dir, "lab.txt");
        Files.write(lab.toPath(), sample.getBytes(StandardCharsets.UTF_8));
        File out = LabCharts.write(lab, "development");
        Assert.assertEquals("LF-development-performance.html", out.getName());
        Assert.assertTrue(LabCharts.parse(sample.replace("beta31", "development")).finished);
        Assert.assertTrue(out.isFile());
        Assert.assertTrue(out.length() > 200);
    }
}
