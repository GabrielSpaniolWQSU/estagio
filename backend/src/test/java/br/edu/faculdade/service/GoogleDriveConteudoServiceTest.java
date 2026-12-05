package br.edu.faculdade.service;

import br.edu.faculdade.controller.GoogleDriveController;
import br.edu.faculdade.model.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import java.nio.file.*;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class GoogleDriveConteudoServiceTest {
 @TempDir Path temp;
 private final GoogleDriveController drive=mock(GoogleDriveController.class);
 private final GoogleDrivePastasService pastas=mock(GoogleDrivePastasService.class);
 private final AtaAnexoStorageService atas=mock(AtaAnexoStorageService.class);
 private final UsuarioService usuarios=mock(UsuarioService.class);
 private final AtomicInteger ids=new AtomicInteger();
 private final ObjectMapper json=new ObjectMapper();
 private DocumentoStorageService documentos;
 private boolean configurado;
 private final Map<String,GoogleDriveController.DocumentoDrive> remotos=new LinkedHashMap<>();
 private final Map<String,byte[]> conteudos=new LinkedHashMap<>();
 private GoogleDriveController.DocumentoDrive remoto(String id,String nome,String pai,boolean pasta,byte[] dados){
  var anterior=remotos.get(id);String versao=anterior==null?"1":Integer.toString(Integer.parseInt(anterior.versao())+1);
  String hash=null;
  if(!pasta)try{hash=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("MD5").digest(dados));}catch(Exception e){throw new IllegalStateException(e);}
  var arquivo=new GoogleDriveController.DocumentoDrive(id,nome,pasta?"application/vnd.google-apps.folder":"text/plain",List.of(pai),versao,hash,pasta?0:dados.length,false);
  remotos.put(id,arquivo);if(!pasta)conteudos.put(id,dados);return arquivo;
 }
 private GoogleDriveConteudoService iniciar() throws Exception {
  if(documentos==null)documentos=new DocumentoStorageService(json,temp.resolve("docs"));
  when(usuarios.listar()).thenReturn(List.of(new Usuario(1L,"Usuário","u@teste","",Perfil.PROFESSOR,true)));
  when(pastas.contextoUsuario(1)).thenReturn(new GoogleDrivePastasService.Contexto(
    new GoogleDriveController.ConexaoEscrita("token","conta"),"documentos","atas"));
  when(atas.listar(1)).thenReturn(List.of());
  doAnswer(invocation->"drive-"+ids.incrementAndGet()).when(drive).reservarIdPasta("token");
  if(!configurado){
   configurado=true;
   when(drive.listarDocumentos(eq("token"),anyString())).thenAnswer(i->remotos.values().stream().filter(f->f.pais().contains(i.getArgument(1))).toList());
   when(drive.obterDocumento(eq("token"),anyString())).thenAnswer(i->remotos.get(i.getArgument(1)));
   when(drive.baixarDocumento(eq("token"),any())).thenAnswer(i->conteudos.get(((GoogleDriveController.DocumentoDrive)i.getArgument(1)).id()));
   doAnswer(i->{String id=i.getArgument(1);if(!remotos.containsKey(id))remoto(id,i.getArgument(2),i.getArgument(3),true,null);return null;})
    .when(drive).garantirPasta(anyString(),anyString(),anyString(),anyString());
   doAnswer(i->{remoto(i.getArgument(1),i.getArgument(2),i.getArgument(3),false,Files.readAllBytes((Path)i.getArgument(4)));return null;})
    .when(drive).enviarArquivo(anyString(),anyString(),anyString(),anyString(),any());
   doAnswer(i->{remotos.remove(i.getArgument(1));return null;}).when(drive).lixeira(anyString(),anyString());
  }
  return new GoogleDriveConteudoService(drive,pastas,documentos,atas,usuarios,json,temp.resolve("sync.json"));
 }
 @Test void sincronizaPastasFilhasArquivosEExclusaoSemDuplicar() throws Exception {
  var service=iniciar();
  var pai=documentos.criarPasta(1,"Pai",null);
  var filha=documentos.criarPasta(1,"Filha",pai.id());
  var item=documentos.enviar(1,new MockMultipartFile("arquivo","teste.txt","text/plain","conteudo".getBytes()),filha.id());
  service.processar();
  assertEquals(3,ids.get());
  verify(drive).garantirPasta("token","drive-1","Pai","documentos");
  verify(drive).garantirPasta("token","drive-2","Filha","drive-1");
  verify(drive).enviarArquivo(eq("token"),eq("drive-3"),eq("teste.txt"),eq("drive-2"),any());
  var reiniciado=iniciar();
  reiniciado.processar();
  assertEquals(3,ids.get());
  verify(drive,times(1)).enviarArquivo(anyString(),anyString(),anyString(),anyString(),any());
  documentos.excluir(1,item.id());
  reiniciado.processar();
  verify(drive).lixeira("token","drive-3");
 }
 @Test void arquivoQueFalhouRetomaMesmoIdAposReinicio() throws Exception{
  var service=iniciar();
  documentos.enviar(1,new MockMultipartFile("arquivo","teste.txt","text/plain","conteudo".getBytes()),null);
  doThrow(new java.io.IOException("falha")).doNothing().when(drive).enviarArquivo(anyString(),anyString(),anyString(),anyString(),any());
  service.processar();
  assertEquals(1,ids.get());
  var reiniciado=iniciar();
  reiniciado.processar();
  assertEquals(1,ids.get());
  verify(drive,times(2)).enviarArquivo(eq("token"),eq("drive-1"),eq("teste.txt"),eq("documentos"),any());
 }
 @Test void anexoVaiParaAtasEAtualizaMesmoArquivo() throws Exception{
  var service=iniciar();
  var conteudo=temp.resolve("ata.docx");Files.writeString(conteudo,"original");
  when(atas.listar(1)).thenReturn(List.of(new AtaAnexoStorageService.Anexo(10,"ata.docx","hash-1",8)));
  when(atas.conteudo(eq(1L),any())).thenReturn(conteudo);
  service.processar();
  when(atas.listar(1)).thenReturn(List.of(new AtaAnexoStorageService.Anexo(10,"revisada.docx","hash-2",9)));
  service.processar();
  assertEquals(1,ids.get());
  verify(drive).enviarArquivo("token","drive-1","ata.docx","atas",conteudo);
  verify(drive).enviarArquivo("token","drive-1","revisada.docx","atas",conteudo);
 }
 @Test void excluirPastaEnviaArvoreParaLixeiraSemEsperarAgendamento()throws Exception{
  var service=iniciar();
  var pai=documentos.criarPasta(1,"Pai",null);
  var filha=documentos.criarPasta(1,"Filha",pai.id());
  documentos.enviar(1,new MockMultipartFile("arquivo","teste.txt","text/plain","conteudo".getBytes()),filha.id());
  service.processar();clearInvocations(drive);
  documentos.excluir(1,pai.id());
  org.springframework.test.util.ReflectionTestUtils.setField(service,"executor",new org.springframework.core.task.SyncTaskExecutor());
  service.exclusaoPendente(1);
  verify(drive).lixeira("token","drive-1");
  verify(drive).lixeira("token","drive-2");
  verify(drive).lixeira("token","drive-3");
  verify(drive,never()).enviarArquivo(anyString(),anyString(),anyString(),anyString(),any());
  assertTrue(service.status(1).contains("lixeira"));
  clearInvocations(drive);iniciar().processar();verify(drive,never()).lixeira(anyString(),anyString());
  verify(drive,never()).enviarArquivo(anyString(),anyString(),anyString(),anyString(),any());
 }
 @Test void exclusaoQueFalhouRetomaAposReinicioAntesDeEnviarOutrosArquivos()throws Exception{
  var service=iniciar();var pai=documentos.criarPasta(1,"Pai",null);service.processar();
  documentos.excluir(1,pai.id());
  doThrow(new IllegalStateException("Drive indisponível")).doAnswer(i->{remotos.remove("drive-1");return null;}).when(drive).lixeira("token","drive-1");
  service.sincronizarExclusoes(1);
  assertTrue(service.status(1).contains("pendente"));
  documentos.enviar(1,new MockMultipartFile("arquivo","novo.txt","text/plain","novo".getBytes()),null);
  doThrow(new java.io.IOException("Falha no envio")).when(drive).enviarArquivo(anyString(),anyString(),anyString(),anyString(),any());
  var reiniciado=iniciar();reiniciado.processar();
  verify(drive,times(2)).lixeira("token","drive-1");
  clearInvocations(drive);reiniciado.processar();verify(drive,never()).lixeira(anyString(),anyString());
 }
 @Test void exclusaoDeAtaEnviaAnexoParaLixeiraEPreservaDocumentos()throws Exception{
  var service=iniciar();documentos.criarPasta(1,"Documentos preservados",null);
  var conteudo=temp.resolve("ata-excluir.docx");Files.writeString(conteudo,"texto");
  when(atas.listar(1)).thenReturn(List.of(new AtaAnexoStorageService.Anexo(10,"ata.docx","hash",5)));
  when(atas.conteudo(eq(1L),any())).thenReturn(conteudo);
  service.processar();clearInvocations(drive);
  when(atas.listar(1)).thenReturn(List.of());
  service.sincronizarExclusoes(1);
  verify(drive).lixeira("token","drive-2");verify(drive,never()).lixeira("token","drive-1");
 }
 @Test void importaArquivosNovosMesmoQuandoContaEstaVaziaEPreservaVinculoAposReinicio()throws Exception{
  var service=iniciar();remoto("externo","arquivo.txt","documentos",false,"novo".getBytes());
  service.processar();var item=documentos.todos(1).getFirst();
  assertEquals("arquivo.txt",item.nome());assertEquals("novo",new String(documentos.baixar(1,item.id())));
  assertTrue(documentos.todos(2).isEmpty());assertTrue(service.revisao(1)>0);
  iniciar().processar();assertEquals(List.of(item),documentos.todos(1));
  verify(drive,never()).enviarArquivo(anyString(),anyString(),anyString(),anyString(),any());
 }
 @Test void importaPastasRenomeacaoMovimentacaoEConteudoSemReenviarVersaoAntiga()throws Exception{
  var service=iniciar();remoto("pasta","Pasta","documentos",true,null);
  remoto("arquivo","original.txt","pasta",false,"original".getBytes());service.processar();
  var pasta=documentos.todos(1).stream().filter(DocumentoStorageService.Item::pasta).findFirst().orElseThrow();
  var arquivo=documentos.todos(1).stream().filter(i->!i.pasta()).findFirst().orElseThrow();
  remoto("pasta","Renomeada","documentos",true,null);remoto("arquivo","atualizado.txt","documentos",false,"alterado no Drive".getBytes());
  service.processar();
  assertEquals("Renomeada",documentos.obter(1,pasta.id()).nome());
  var atualizado=documentos.obter(1,arquivo.id());assertNull(atualizado.paiId());assertEquals("atualizado.txt",atualizado.nome());
  assertEquals("alterado no Drive",new String(documentos.baixar(1,arquivo.id())));
  assertEquals(List.of(documentos.obter(1,pasta.id())),documentos.caminho(1,pasta.id()));
  verify(drive,never()).enviarArquivo(anyString(),anyString(),anyString(),anyString(),any());
 }
 @Test void exclusaoNoDriveNaoRecriaArquivoEMovimentoParaForaNaoEnviaParaLixeira()throws Exception{
  var service=iniciar();remoto("arquivo","teste.txt","documentos",false,"original".getBytes());service.processar();
  remoto("arquivo","teste.txt","fora-da-pasta",false,"original".getBytes());service.processar();
  assertTrue(documentos.todos(1).isEmpty());iniciar().processar();
  assertTrue(remotos.containsKey("arquivo"));verify(drive,never()).lixeira(anyString(),anyString());
  verify(drive,never()).enviarArquivo(anyString(),anyString(),anyString(),anyString(),any());
 }
 @Test void exclusaoDePastaRemotaPreservaFilhoLocalAindaNaoEnviado()throws Exception{
  var service=iniciar();remoto("pasta","Pasta","documentos",true,null);service.processar();
  var pasta=documentos.todos(1).getFirst();
  var arquivo=documentos.enviar(1,new MockMultipartFile("arquivo","pendente.txt","text/plain","preservado".getBytes()),pasta.id());
  remotos.remove("pasta");service.processar();
  var preservado=documentos.obter(1,arquivo.id());assertNull(preservado.paiId());
  assertEquals("preservado",new String(documentos.baixar(1,arquivo.id())));
  assertEquals(1,documentos.todos(1).size());
 }
 @Test void conflitoMantemCopiaLocalEAceitaAtualizacaoRemota()throws Exception{
  var service=iniciar();remoto("arquivo","teste.txt","documentos",false,"original".getBytes());service.processar();
  var arquivo=documentos.todos(1).getFirst();Files.writeString(documentos.conteudo(1,arquivo.id()),"alterado localmente");
  remoto("arquivo","teste.txt","documentos",false,"alterado remotamente".getBytes());service.processar();
  assertEquals("alterado remotamente",new String(documentos.baixar(1,arquivo.id())));
  var copia=documentos.todos(1).stream().filter(i->i.nome().contains("cópia local")).findFirst().orElseThrow();
  assertEquals("alterado localmente",new String(documentos.baixar(1,copia.id())));
  assertEquals(2,documentos.todos(1).size());
 }
 @Test void falhaNaConsultaNaoApagaDadosNemEnviaVersaoAntiga()throws Exception{
  var service=iniciar();remoto("arquivo","teste.txt","documentos",false,"original".getBytes());service.processar();
  var antes=documentos.todos(1);clearInvocations(drive);
  when(drive.listarDocumentos("token","documentos")).thenThrow(new IllegalStateException("Consulta incompleta"));service.processar();
  assertEquals(antes,documentos.todos(1));assertEquals("original",new String(documentos.baixar(1,antes.getFirst().id())));
  verify(drive,never()).lixeira(anyString(),anyString());verify(drive,never()).enviarArquivo(anyString(),anyString(),anyString(),anyString(),any());
 }
 @Test void exportaDocumentoGoogleComoWordSemAlterarOriginalRemoto()throws Exception{
  var service=iniciar();
  remotos.put("google-doc",new GoogleDriveController.DocumentoDrive("google-doc","Ata","application/vnd.google-apps.document",List.of("documentos"),"1",null,0,false));
  conteudos.put("google-doc","word exportado".getBytes());service.processar();
  var arquivo=documentos.todos(1).getFirst();assertEquals("Ata.docx",arquivo.nome());
  assertEquals("word exportado",new String(documentos.baixar(1,arquivo.id())));
  iniciar().processar();assertEquals(1,documentos.todos(1).size());
  verify(drive,never()).enviarArquivo(anyString(),anyString(),anyString(),anyString(),any());
 }
 @Test void falhaNoDownloadNaoSubstituiCopiaAnterior()throws Exception{
  var service=iniciar();remoto("arquivo","teste.txt","documentos",false,"original".getBytes());service.processar();
  var arquivo=documentos.todos(1).getFirst();remoto("arquivo","teste.txt","documentos",false,"nova versão".getBytes());
  when(drive.baixarDocumento(eq("token"),any())).thenThrow(new IllegalStateException("Download indisponível"));service.processar();
  assertEquals("original",new String(documentos.baixar(1,arquivo.id())));
  verify(drive,never()).enviarArquivo(anyString(),anyString(),anyString(),anyString(),any());
 }
 @Test void interrupcaoAposRegistrarRemocaoRemotaRetomaSemApagarArquivoMovido()throws Exception{
  iniciar();documentos=spy(documentos);var service=iniciar();
  remoto("arquivo","teste.txt","documentos",false,"original".getBytes());service.processar();
  remoto("arquivo","teste.txt","fora-da-pasta",false,"original".getBytes());
  doThrow(new java.io.IOException("Falha temporária")).doCallRealMethod().when(documentos).removerImportados(eq(1L),anySet());
  service.processar();assertFalse(documentos.todos(1).isEmpty());
  iniciar().processar();assertTrue(documentos.todos(1).isEmpty());assertTrue(remotos.containsKey("arquivo"));
  verify(drive,never()).lixeira(anyString(),anyString());
 }
 @Test void mudancaSomenteLocalEEnviadaSemCriarConflito()throws Exception{
  var service=iniciar();var item=documentos.enviar(1,new MockMultipartFile("arquivo","teste.txt","text/plain","original".getBytes()),null);
  service.processar();Files.writeString(documentos.conteudo(1,item.id()),"modificado");service.processar();
  assertEquals(1,documentos.todos(1).size());assertEquals("modificado",new String(conteudos.get("drive-1")));
 }
 @Test void restauraConteudoAusenteSemRecriarArquivoRemoto()throws Exception{
  var service=iniciar();remoto("arquivo","teste.txt","documentos",false,"original".getBytes());service.processar();
  var arquivo=documentos.todos(1).getFirst();Files.delete(documentos.conteudo(1,arquivo.id()));service.processar();
  assertEquals("original",new String(documentos.baixar(1,arquivo.id())));
  verify(drive,never()).enviarArquivo(anyString(),anyString(),anyString(),anyString(),any());
 }
}
