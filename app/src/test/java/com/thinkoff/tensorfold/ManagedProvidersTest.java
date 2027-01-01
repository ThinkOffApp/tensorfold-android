package com.thinkoff.tensorfold;

import org.json.*;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.*;

public class ManagedProvidersTest {
    private static ManagedProviders.Change change(JSONObject all,String action,JSONObject args) throws Exception {
        return new ManagedProviders.Change(all,"42",Set.of("localfrontier","reserved"),action+"_tool_provider",args);
    }

    @Test public void scopeCollisionAndUpdates() throws Exception {
        JSONObject all=new JSONObject();
        JSONObject args=new JSONObject().put("name","Demo").put("url","https://example.org/mcp");
        ManagedProviders.Change c=change(all,"register",args);
        assertFalse(c.enabled);
        assertEquals("42",c.owner);
        all.put(c.target,c.record(false));
        assertThrows(IllegalArgumentException.class,()->change(all,"register",args));
        all.put("busy",c.record(false));
        for(String value:new String[]{"BUSY","reserved","bad-name"," foo","a__b","é",""}) {
            JSONObject proposal=new JSONObject().put("name","demo").put("new_name",value);
            assertThrows(IllegalArgumentException.class,()->change(all,"update",proposal));
        }
        ManagedProviders.Change edit=change(all,"update",args.put("scope","persistent").put("new_name","NewDemo"));
        assertEquals("",edit.owner);
        assertTrue(edit.review().contains("newdemo"));
        assertThrows(IllegalArgumentException.class,()->new ManagedProviders.Change(all,"43",Set.of(),"enable_tool_provider",args));
        assertEquals("demo",c.target);
        for(String url:new String[]{"file:///tmp/a","https://foo:bar@example.org","https://example.org?token=x"})
            assertThrows(IllegalArgumentException.class,()->ManagedProviders.endpoint(url));
    }

    @Test public void alternativesAndExamples() throws Exception {
        for(String name:new String[]{"a23","NewTermux","ZWORD"}) assertTrue(ToolGlob.matches("*termux*|zword|a??",name));
        assertFalse(ToolGlob.matches("*termux*|zword|a??","zword2"));
        McpSettings.Selected suite=McpSettingsTest.suite(McpConfig.BUILTIN_SPEC,"list_tool_providers","search_tools");
        assertSame(McpSettings.resolveBinding(suite,"list_servers"),McpSettings.resolveBinding(suite,"list_tool_providers"));
        JSONObject args=new JSONObject().put("name","search_tools");
        JSONObject row=new JSONObject(McpSuiteBridge.searchToolsIn(suite,args.toString())).getJSONArray("tools").getJSONObject(0);
        assertFalse(row.has("examples"));
        args.put("examples",true);
        row=new JSONObject(McpSuiteBridge.searchToolsIn(suite,args.toString())).getJSONArray("tools").getJSONObject(0);
        assertEquals("*read*",row.getJSONArray("examples").getJSONObject(0).getString("name"));
    }
}
