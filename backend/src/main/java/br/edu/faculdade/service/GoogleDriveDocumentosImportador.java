package br.edu.faculdade.service;

import br.edu.faculdade.controller.GoogleDriveController;
import br.edu.faculdade.controller.GoogleDriveController.DocumentoDrive;
import br.edu.faculdade.service.GoogleDriveConteudoService.Vinculo;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.security.MessageDigest;
import java.util.*;

/** Reconcilia somente a árvore Documentos da conta, preservando conflitos locais. */
final class GoogleDriveDocumentosImportador {
 private final GoogleDriveController drive;
 private final DocumentoStorageService documentos;
 private record Entrada(DocumentoDrive arquivo,String pai) {}
 GoogleDriveDocumentosImportador(GoogleDriveController drive,DocumentoStorageService documentos){this.drive=drive;this.documentos=documentos;}

 static String versao(DocumentoDrive arquivo,String pai){
  return String.join("|",Objects.toString(arquivo.versao(),""),Objects.toString(arquivo.nome(),""),
    Objects.toString(arquivo.mimeType(),""),Objects.toString(pai,""),Objects.toString(arquivo.md5(),""),Long.toString(arquivo.size()),
    Objects.toString(arquivo.pais(),""));
 }
 int importar(long usuario,GoogleDrivePastasService.Contexto contexto,Map<String,Vinculo> plano,Runnable salvar,Runnable alterou) throws IOException {
  String token=contexto.conexao().token(),raiz=contexto.documentos();
  // Não se interpretam falhas, páginas incompletas ou ausência da raiz como exclusões.
  var remoto=lerArvore(token,raiz);
  var chaves=new HashMap<String,String>();
  plano.forEach((chave,v)->{if(chave.startsWith("doc-"))chaves.put(v.id(),chave);});
  for(String id:remoto.keySet())chaves.computeIfAbsent(id,k->"doc-"+UUID.nameUUIDFromBytes(
    (contexto.conexao().conta()+":"+usuario+":"+k).getBytes(StandardCharsets.UTF_8)));
  int ignorados=0;
  for(var entrada:remoto.values()){
   var arquivo=entrada.arquivo();
   if(!arquivo.suportado()||arquivo.size()>100L*1024*1024){ignorados++;continue;}
   String chave=chaves.get(arquivo.id()),id=chave.substring(4);
   var v=plano.get(chave);
   var local=local(usuario,id);
   // Uma exclusão local feita enquanto a consulta estava em andamento prevalece sobre a importação.
   if(v!=null&&!v.importando()&&!v.removidoNoDrive()&&local==null)continue;
   String assinatura=local==null?null:assinatura(usuario,local);
   String versao=versao(arquivo,entrada.pai());
   boolean mudouDrive=v==null||v.importando()||v.removidoNoDrive()||!Objects.equals(v.versao(),versao);
   if(!mudouDrive&&(arquivo.pasta()||assinatura!=null))continue;
   boolean mudouLocal=v!=null&&v.hash()!=null&&!v.removidoNoDrive()
     &&assinatura!=null&&!v.hash().equals(assinatura);
   String pai=raiz.equals(entrada.pai())?null:chaves.get(entrada.pai()).substring(4);
   byte[] conteudo=null;
   if(!arquivo.pasta()){
    boolean conteudoIgual=local!=null&&assinatura!=null&&arquivo.md5()!=null
      &&arquivo.md5().equalsIgnoreCase(md5(documentos.baixar(usuario,id)));
    if(!conteudoIgual){
     conteudo=drive.baixarDocumento(token,arquivo);
     if(arquivo.md5()!=null&&arquivo.exportacao()==null&&!arquivo.md5().equalsIgnoreCase(md5(conteudo)))
      throw new IOException("O arquivo do Drive mudou durante o download. Haverá uma nova tentativa.");
     var atual=drive.obterDocumento(token,arquivo.id());
     if(atual.trashed()||!versao.equals(versao(atual,entrada.pai())))
      throw new IOException("O arquivo do Drive mudou durante o download. Haverá uma nova tentativa.");
    }
   }
   if(v==null){
    String esperado=arquivo.pasta()?"pronta":hash(conteudo)+":"+arquivo.nomeLocal();
    atualizar(plano,chave,new Vinculo(arquivo.id(),esperado,arquivo.pasta(),null,true,false),salvar);
   }
   synchronized(documentos){
    if(!Objects.equals(local,local(usuario,id))||local!=null&&!Objects.equals(assinatura,assinatura(usuario,local)))continue;
    if(mudouLocal&&!local.pasta()){documentos.preservarCopiaLocal(usuario,local);alterou.run();}
    long tamanho=arquivo.pasta()?0:conteudo==null?local.tamanho():conteudo.length;
    var novo=new DocumentoStorageService.Item(id,arquivo.nomeLocal(),pai,arquivo.pasta(),tamanho);
    if(!documentos.importarDrive(usuario,local,assinatura,novo,conteudo))continue;
    alterou.run();
    atualizar(plano,chave,new Vinculo(arquivo.id(),documentos.assinatura(usuario,novo),arquivo.pasta(),versao,false,false),salvar);
   }
  }
  removerAusentes(usuario,remoto,plano,salvar,alterou);
  return ignorados;
 }
 private LinkedHashMap<String,Entrada> lerArvore(String token,String raiz){
  var resultado=new LinkedHashMap<String,Entrada>();var fila=new ArrayDeque<String>();fila.add(raiz);
  var pastas=new HashSet<String>();pastas.add(raiz);
  while(!fila.isEmpty()){
   String pai=fila.removeFirst();
   for(var item:drive.listarDocumentos(token,pai)){
    if(item==null||item.trashed())continue;
    if(item.id()==null||!item.id().matches("[A-Za-z0-9_-]{1,200}")||resultado.putIfAbsent(item.id(),new Entrada(item,pai))!=null||raiz.equals(item.id()))
     throw new IllegalStateException("O Drive retornou uma estrutura de pastas inconsistente. Os arquivos foram preservados.");
    if(item.pasta()){
     if(!pastas.add(item.id()))throw new IllegalStateException("A estrutura do Drive contém um ciclo.");
     fila.addLast(item.id());
    }
   }
  }
  return resultado;
 }
 private void removerAusentes(long usuario,Map<String,Entrada> remoto,Map<String,Vinculo> plano,Runnable salvar,Runnable alterou) throws IOException {
  var ausentes=plano.entrySet().stream().filter(e->e.getKey().startsWith("doc-")&&!remoto.containsKey(e.getValue().id())
    &&(e.getValue().hash()!=null||e.getValue().importando()||e.getValue().removidoNoDrive())).map(Map.Entry::getKey).toList();
  if(ausentes.isEmpty())return;
  // Primeiro grava a origem da remoção: uma interrupção não pode mandar à lixeira um arquivo movido para fora da árvore.
  for(String chave:ausentes){var v=plano.get(chave);atualizar(plano,chave,new Vinculo(v.id(),v.hash(),v.pasta(),v.versao(),v.importando(),true),salvar);}
  synchronized(documentos){
   var removidos=new HashSet<String>();
   for(String chave:ausentes){
    var item=local(usuario,chave.substring(4));var v=plano.get(chave);
    if(item!=null){
     String hash=assinatura(usuario,item);
     if(!item.pasta()&&hash!=null&&!Objects.equals(hash,v.hash())){documentos.preservarCopiaLocal(usuario,item);alterou.run();}
     removidos.add(item.id());
    }
   }
   if(!removidos.isEmpty()){documentos.removerImportados(usuario,removidos);alterou.run();}
   var antigos=new HashMap<String,Vinculo>();ausentes.forEach(k->antigos.put(k,plano.remove(k)));
   try{salvar.run();}catch(RuntimeException e){plano.putAll(antigos);throw e;}
  }
 }
 private DocumentoStorageService.Item local(long usuario,String id) throws IOException {
  return documentos.todos(usuario).stream().filter(i->id.equals(i.id())).findFirst().orElse(null);
 }
 private String assinatura(long usuario,DocumentoStorageService.Item item) throws IOException {
  try{return documentos.assinatura(usuario,item);}catch(NoSuchFileException e){return null;}
 }
 private static String md5(byte[] dados){
  try{return HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(dados));}
  catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
 }
 private static String hash(byte[] dados){
  if(dados==null)return "";
  try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(dados));}
  catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
 }
 static void atualizar(Map<String,Vinculo> plano,String chave,Vinculo novo,Runnable salvar){
  var anterior=plano.put(chave,novo);
  try{salvar.run();}catch(RuntimeException e){if(anterior==null)plano.remove(chave);else plano.put(chave,anterior);throw e;}
 }
}
