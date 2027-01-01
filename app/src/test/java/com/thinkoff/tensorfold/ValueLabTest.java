package com.thinkoff.tensorfold;

import java.io.File;
import java.nio.file.Files;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class ValueLabTest {
    @Test public void directCompletionAndAbstention()throws Exception{
        assertEquals("B",DirectAnswer.answer(new ChoiceLab.Row("LAB 0.1 0.8 0.1 mass=0.92 depth=0 top=33")));
        assertNull(DirectAnswer.answer(new ChoiceLab.Row("LAB 0.1 0.8 0.1 mass=0.12 depth=0 top=33")));
        assertTrue(DirectAnswer.handoff("HANDOFF."));
        assertTrue(DirectAnswer.handoff("<tool_call>"));
        assertFalse(DirectAnswer.handoff("Tokyo"));
        String input=DirectAnswer.request("A or B?");
        JSONArray chat=new JSONArray("[{"+input.substring(input.indexOf("\"role\"")));
        assertEquals(new JSONArray(input).getJSONObject(0).getString("content"),chat.getJSONObject(0).getString("content"));
    }
    @Test public void clockAndFormatting(){
        assertTrue(ValueLab.clock("Read the UTC clock now."));
        assertFalse(ValueLab.clock("At 10:00 UTC, add 35 minutes."));
        assertTrue(ValueLab.semantic("54 - 7 = **47**","47"));
        assertFalse(ValueLab.semantic("54 - 7 = 147","47"));
        assertFalse(ValueLab.semantic("47 - 7 = 40","47"));
    }
    @Test public void actualShellChecks()throws Exception{
        File dir=Files.createTempDirectory("testproject").toFile();
        for(int i=0;i<3;i++){
            for(int j=0;j<3;j++){
                ShellLab.write(dir,i,j);
                assertEquals(j==ShellLab.CORRECT[i],ShellLab.runCheck(dir,i).endsWith("PASS"));
            }
            Files.delete(new File(dir,ShellLab.FILE[i]).toPath());
        }
        Files.delete(dir.toPath());
    }
    @Test public void codingFixture()throws Exception{
        JSONObject task=new JSONObject().put("name","foo").put("inputs",new JSONArray("[[1]]"))
            .put("prompt","function foo(x){").put("expected","secret");
        String js=CodeLab.script(task,"```js\nfunction foo(x){return x;}\n```");
        assertFalse(js.contains("secret"));
        assertFalse(js.contains("```"));
        assertTrue(js.contains("foo(...args)"));
    }
}
