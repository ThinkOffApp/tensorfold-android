package com.thinkoff.tensorfold;
public class LoopTest {
 @org.junit.Test public void bearer()throws Exception{try(LoopMcp m=new LoopMcp()){Remote r=new Remote(m.url,"fixture-only"); Remote.Operation op=r.list().get(0); org.junit.Assert.assertTrue(r.invoke(op,"{\"timezone\":\"UTC\"}").contains("UTC")); org.junit.Assert.assertTrue(m.authenticated>=7);org.junit.Assert.assertEquals(1,m.calls);}}
 @org.junit.Test public void addresses(){org.junit.Assert.assertTrue(McpSettings.local("http://127.0.0.1:8080/mcp")); org.junit.Assert.assertTrue(McpSettings.local("http://[::1]/")); org.junit.Assert.assertFalse(McpSettings.local("http://192.0.2.1/"));}
 @org.junit.Test public void test()throws Exception{
  try(LoopMcp m=new LoopMcp()){
   try{org.junit.Assert.assertTrue(TimeProbe.run(m.url,"UTC").contains("UTC"));org.junit.Assert.assertEquals(1,m.calls);}
   finally{System.out.println(m.trace);}
  }
 }
}
