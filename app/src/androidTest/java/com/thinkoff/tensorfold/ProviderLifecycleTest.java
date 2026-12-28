package com.thinkoff.tensorfold;

import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.UUID;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class ProviderLifecycleTest {
    @Test public void disabledRegistrationStaysInChatAndExportsOnlyProposals() throws Exception {
        Context ctx=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String id=UUID.randomUUID().toString();
        String key="demo"+id.substring(0,8);
        McpSettings.Selected base=new McpSettings.Selected();
        McpSettings.Binding b=new McpSettings.Binding();
        b.link=new LocalMcp(McpConfig.BUILTIN_SPEC,ctx);
        b.serverName="localfrontier";
        b.operation=b.link.list().stream().filter(op->op.getName().equals("register_tool_provider")).findFirst().get();
        b.callName="localfrontier__register_tool_provider";
        base.bindings.add(b);
        assertTrue(ManagedProviders.manages(b));
        JSONObject input=new JSONObject().put("name",key).put("url","https://example.invalid/mcp");
        try {
            ManagedProviders.Change c=new ManagedProviders.Change(ManagedProviders.read(ctx),id,
                    ManagedProviders.reserved(base),"register_tool_provider",input);
            assertFalse(ManagedProviders.read(ctx).has(key));
            ManagedProviders.apply(ctx,c);
            assertFalse(ManagedProviders.read(ctx).getJSONObject(key).getBoolean("enabled"));
            assertTrue(ManagedProviders.attach(ctx,id,base).providers.stream().anyMatch(p->key.equals(p.namespace)));
            assertFalse(ManagedProviders.attach(ctx,"other",base).providers.stream().anyMatch(p->key.equals(p.namespace)));
            JSONObject proposal=ManagedProviders.exportChat(ctx,id).getJSONObject(0);
            assertEquals(2,proposal.length());
            assertEquals(key,proposal.getString("name"));
            assertEquals(input.getString("url"),proposal.getString("url"));
            try { ManagedProviders.apply(ctx,c); fail("stale approval"); }
            catch(IllegalStateException expected) {}
        } finally {
            ManagedProviders.forget(ctx,id);
        }
        assertFalse(ManagedProviders.read(ctx).has(key));
    }
}
