package com.thinkoff.tensorfold;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

// Test-only stateless MCP endpoint. No phone permissions or external network.
final class LoopMcp implements AutoCloseable {
 final ServerSocket server = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"));
 final String url="http://127.0.0.1:"+server.getLocalPort()+"/mcp";
 volatile String report;
 volatile int calls;
 volatile int authenticated;
 volatile String trace="";
 LoopMcp() throws IOException {
  new Thread(()->{
   while(!server.isClosed()) try(Socket s=server.accept()){
    s.setSoTimeout(3000);
    serve(s);
   } catch(Exception e){ if(!server.isClosed()) trace+=e+" "; }
  },"lab-loopback").start();
 }
 void serve(Socket s)throws Exception {
  DataInputStream in=new DataInputStream(s.getInputStream());
  String line=in.readLine();
  if(line==null)return;
  boolean post=line.startsWith("POST /mcp ");
  int n=0;
  while(!(line=in.readLine()).isEmpty()){
   if(line.equalsIgnoreCase("Authorization: Bearer fixture-only"))authenticated++;
   if(line.toLowerCase(java.util.Locale.ROOT).startsWith("content-length:")) n=Integer.parseInt(line.substring(15).trim());
  }
  String status="405 Method Not Allowed", body="";
  if(post && n>0 && n<65536){
   byte[] b=new byte[n]; in.readFully(b);
   JSONObject q=new JSONObject(new String(b,StandardCharsets.UTF_8));
   String method=q.getString("method");
   trace+=method+" ";
   String result;
   switch(method){
    case "initialize": result="{\"protocolVersion\":\"2025-11-25\",\"capabilities\":{\"tools\":{}},\"serverInfo\":{\"name\":\"PhoneFixture\",\"version\":\"1\"}}";break;
    case "tools/list":
     if(report!=null){
      result="{\"tools\":[{\"name\":\"read_report\",\"description\":\"Read fixture test output\",\"inputSchema\":{\"type\":\"object\",\"properties\":{}}}]}";
      break;
     }
     result="{\"tools\":[{\"name\":\"get_current_time\",\"description\":\"Current UTC time\",\"inputSchema\":{\"type\":\"object\",\"properties\":{\"timezone\":{\"type\":\"string\"}},\"required\":[\"timezone\"]}}]}";break;
    case "tools/call":
     JSONObject p=q.getJSONObject("params");
     if(report!=null && "read_report".equals(p.getString("name"))){
      calls++;
      result="{\"content\":[{\"type\":\"text\",\"text\":"+JSONObject.quote(report)+"}]}";
      break;
     }
     if(!"get_current_time".equals(p.getString("name"))||!"UTC".equals(p.getJSONObject("arguments").getString("timezone")))throw new IOException("bad arguments");
     calls++;
     result="{\"content\":[{\"type\":\"text\",\"text\":\"UTC "+java.time.Instant.now()+"\"}]}";break;
    default: result="{}";
   }
   if(q.has("id")){
    status="200 OK";
    body=new JSONObject().put("jsonrpc","2.0").put("id",q.get("id")).put("result",new JSONObject(result)).toString();
   }else status="202 Accepted";
  }
  s.getOutputStream().write(("HTTP/1.1 "+status+"\r\nContent-Type: application/json\r\nConnection: close\r\nContent-Length: "+body.getBytes("UTF-8").length+"\r\n\r\n"+body).getBytes("UTF-8"));
 }
 public void close()throws IOException{server.close();}
}
