package com.thinkoff.tensorfold;
import android.app.*;
import android.widget.*;
import android.security.keystore.*;
import java.io.*;
import java.net.*;
import java.nio.file.Files;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import org.json.*;
import java.util.*;

final class McpSettings {
 final Activity a;
 final File dir;
 static volatile Selected selected;
 static final class Selected {
 McpLink link;
 Remote.Operation operation;
 File source;
 }
 McpSettings(Activity a){this.a=a;dir=new File(a.getNoBackupFilesDir(),"servers");dir.mkdirs();}
 static synchronized java.security.Key key()throws Exception{
  KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
  String id="LocalFrontier.MCP.v1";
  if(ks.containsAlias(id))return ks.getKey(id,null);
  KeyGenerator k=KeyGenerator.getInstance("AES","AndroidKeyStore");
  k.init(new KeyGenParameterSpec.Builder(id,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
  return k.generateKey();
 }
 static boolean local(String url){
  try{
   String host=URI.create(url).getHost();
   if("localhost".equalsIgnoreCase(host))return true;
   if(!host.matches("[0-9.]+")&&!host.contains(":"))return false;
   InetAddress ip=InetAddress.getByName(host);
   return ip.isLoopbackAddress()||NetworkInterface.getByInetAddress(ip)!=null;
  }catch(Exception e){return false;}
 }
 void notice(String s){Toast.makeText(a,s,Toast.LENGTH_LONG).show();}
 File save(String url,String token)throws Exception{
  McpLinks.open(url,token,a);
  Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key());
  byte[] bytes=c.doFinal(new JSONArray().put(url).put(token).toString().getBytes("UTF-8"));
  File outFile=new File(dir,UUID.randomUUID().toString());
  try(FileOutputStream out=new FileOutputStream(outFile)){
   out.write(c.getIV());out.write(bytes);
  }
  return outFile;
 }
 static void consumeBootstrap(Activity a){
  if(!"github".equals(BuildConfig.FLAVOR))return;
  File boot=new File(a.getFilesDir(),"mcp-bootstrap.json");
  if(!boot.isFile())return;
  try{
   JSONArray entries=new JSONArray(new String(Files.readAllBytes(boot.toPath()),"UTF-8"));
   if(!boot.delete())boot.deleteOnExit();
   McpSettings ms=new McpSettings(a);
   File last=null; String enableTool=null; McpLink lastLink=null;
   for(int i=0;i<entries.length();i++){
    JSONObject e=entries.getJSONObject(i);
    String url=e.getString("url");
    String token=e.optString("token","");
    lastLink=McpLinks.open(url,token,a);
    last=ms.save(url,token);
    enableTool=e.optString("enableTool",null);
   }
   if(last!=null&&lastLink!=null)ms.enableToolAsync(last,lastLink,enableTool);
  }catch(Exception ex){new McpSettings(a).notice("MCP bootstrap failed: "+ex.getMessage());}
 }
 void enableToolAsync(File f,McpLink r,String want){
  Runnable go=()->new Thread(()->{
   try{
    List<Remote.Operation> ops=r.list();
    Remote.Operation pick=null;
    if(want!=null&&!want.isEmpty())for(Remote.Operation o:ops)if(want.equals(o.getName())){pick=o;break;}
    if(pick==null&&!ops.isEmpty())pick=ops.get(0);
    if(pick==null){a.runOnUiThread(()->notice("MCP bootstrap: server had no tools"));return;}
    Selected next=new Selected();next.source=f;next.link=r;next.operation=pick;selected=next;
    final String name=pick.getName();
    a.runOnUiThread(()->notice("MCP bootstrap: enabled "+name+". Start a new chat."));
   }catch(Exception e){a.runOnUiThread(()->notice("MCP bootstrap discovery failed"));}
  },"mcp-bootstrap").start();
  if(r.getUrl().startsWith("http:")&&!local(r.getUrl()))
   new AlertDialog.Builder(a).setTitle("Unencrypted HTTP").setMessage("People on this network could read your token, arguments and results.").setPositiveButton("Connect",(d,w)->go.run()).setNegativeButton("Cancel",null).show();
  else go.run();
 }
 McpLink load(File file)throws Exception{
  byte[] b=Files.readAllBytes(file.toPath());
  Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,b,0,12));
  JSONArray j=new JSONArray(new String(c.doFinal(b,12,b.length-12),"UTF-8"));
  return McpLinks.open(j.getString(0),j.getString(1),a);
 }
 void show(){
  File[] files=dir.listFiles();if(files==null)return;
  ArrayList<String> names=new ArrayList<>();
  for(File f:files)try{names.add((selected!=null&&f.equals(selected.source)?"✓ ":"")+load(f).getUrl());}catch(Exception e){names.add("Unreadable entry");}
  names.add("+ Add server");
  new AlertDialog.Builder(a).setTitle("MCP servers").setItems(names.toArray(new String[0]),(d,i)->{
   if(i==files.length){add();return;}
   File f=files[i];
   new AlertDialog.Builder(a).setTitle(names.get(i)).setItems(new String[]{"Enable MCP · select tool","Disable MCP","Remove"},(x,k)->{
    if(k==0){try{connect(f,load(f));}catch(Exception e){notice("Unable to read server");}return;}
    if(selected!=null&&f.equals(selected.source))selected=null;
    if(k==2&&!f.delete())notice("Removal failed");
    show();
   }).show();
  }).setNegativeButton("Close",null).show();
 }
 void add(){
  LinearLayout l=new LinearLayout(a);l.setOrientation(LinearLayout.VERTICAL);l.setPadding(36,8,36,8);
  EditText url=new EditText(a),secret=new EditText(a);
  url.setHint("local://python or http://host:port/mcp");url.setSingleLine();
  secret.setHint("Bearer token (optional, token only)");secret.setSingleLine();secret.setInputType(129);secret.setSaveEnabled(false);
  l.addView(url);l.addView(secret);
  new AlertDialog.Builder(a).setTitle("Add MCP server").setView(l).setPositiveButton("Save",(d,w)->{
   try{save(url.getText().toString().trim(),secret.getText().toString().trim());show();}catch(Exception e){notice("Check URL and token or device keystore");}
  }).setNegativeButton("Cancel",null).show();
 }
 void connect(File f,McpLink r){
  Runnable go=()->{
   notice("Discovering tools…");
   new Thread(()->{
    try{
     List<Remote.Operation> ops=r.list();
     a.runOnUiThread(()->{
      if(a.isDestroyed()||!f.exists())return;
      if(ops.isEmpty()){notice("Server advertised no tools");return;}
      String[] titles=new String[ops.size()];
      for(int i=0;i<titles.length;i++)titles[i]=ops.get(i).getName();
      new AlertDialog.Builder(a).setTitle("Enable one tool for new chats").setItems(titles,(d,i)->{
       Selected next=new Selected();next.source=f;next.link=r;next.operation=ops.get(i);selected=next;
       notice("Enabled "+titles[i]+". Start a new chat.");
      }).show();
     });
    }catch(Exception e){a.runOnUiThread(()->notice("Discovery failed. Check URL, authentication and Streamable HTTP support."));}
   }).start();
  };
  if(r.getUrl().startsWith("http:")&&!local(r.getUrl()))
   new AlertDialog.Builder(a).setTitle("Unencrypted HTTP").setMessage("People on this network could read your token, arguments and results.").setPositiveButton("Connect",(d,w)->go.run()).setNegativeButton("Cancel",null).show();
  else go.run();
 }
 static String prompt(Selected s){
  Remote.Operation operation=s.operation;
  return "\nAdditional tool mcp_remote for "+operation.getName()+" ("+operation.getDescription()+"). Schema "+operation.getSchema()+"\nUse exactly <tool_call><function=mcp_remote><parameter=arguments>JSON_OBJECT</parameter></function></tool_call> alone, replacing JSON_OBJECT with the JSON arguments.";
 }
}
