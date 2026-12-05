package br.edu.faculdade.controller;

import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.http.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import static org.hamcrest.Matchers.containsString;
import java.util.List;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import org.springframework.test.web.client.RequestMatcher;
import org.springframework.web.util.UriComponentsBuilder;

class GoogleDriveDocumentosTest {
 private RequestMatcher parametro(String nome,String valor){return request->{
  var recebido=UriComponentsBuilder.fromUri(request.getURI()).build().getQueryParams().getFirst(nome);
  assertNotNull(recebido);assertEquals(valor,URLDecoder.decode(recebido,StandardCharsets.UTF_8));
 };}
 private final RestClient.Builder builder=RestClient.builder();
 private final MockRestServiceServer server=MockRestServiceServer.bindTo(builder).build();
 private GoogleDriveController controller(){
  var c=new GoogleDriveController("id","secret","http://localhost/callback");ReflectionTestUtils.setField(c,"google",builder.build());return c;
 }
 private void raiz(){server.expect(requestTo(containsString("/files/raiz?fields=")))
  .andExpect(header("Authorization","Bearer token"))
  .andRespond(withSuccess("{\"id\":\"raiz\",\"name\":\"Documentos\",\"mimeType\":\"application/vnd.google-apps.folder\"}",MediaType.APPLICATION_JSON));}
 @Test void listaTodasAsPaginasDaPastaComFiltroEIdentificaMetadados(){
  var c=controller();raiz();
  server.expect(parametro("q","'raiz' in parents and trashed = false"))
   .andRespond(withSuccess("{\"nextPageToken\":\"pagina-2\",\"files\":[{\"id\":\"a\",\"name\":\"Ata.docx\",\"mimeType\":\"text/plain\",\"parents\":[\"raiz\"],\"version\":\"3\",\"size\":\"10\",\"md5Checksum\":\"hash\"}]}",MediaType.APPLICATION_JSON));
  server.expect(queryParam("pageToken","pagina-2"))
   .andRespond(withSuccess("{\"files\":[{\"id\":\"b\",\"name\":\"Pasta\",\"mimeType\":\"application/vnd.google-apps.folder\"}]}",MediaType.APPLICATION_JSON));
  var itens=c.listarDocumentos("token","raiz");assertEquals(2,itens.size());
  assertEquals("3",itens.getFirst().versao());assertEquals(10,itens.getFirst().size());assertTrue(itens.getLast().pasta());server.verify();
 }
 @Test void consultaIncompletaNuncaEquivaleAPastaVazia(){
  var c=controller();raiz();server.expect(parametro("q","'raiz' in parents and trashed = false"))
   .andRespond(withSuccess("{\"incompleteSearch\":true,\"files\":[]}",MediaType.APPLICATION_JSON));
  assertThrows(IllegalStateException.class,()->c.listarDocumentos("token","raiz"));server.verify();
 }
 @Test void recusaRaizNaLixeiraSemConsultarLista(){
  var c=controller();server.expect(requestTo(containsString("/files/raiz?fields=")))
   .andRespond(withSuccess("{\"id\":\"raiz\",\"mimeType\":\"application/vnd.google-apps.folder\",\"trashed\":true}",MediaType.APPLICATION_JSON));
  assertThrows(IllegalStateException.class,()->c.listarDocumentos("token","raiz"));server.verify();
 }
 @Test void paginaRepetidaInterrompeSnapshot(){
  var c=controller();raiz();
  server.expect(parametro("q","'raiz' in parents and trashed = false"))
   .andRespond(withSuccess("{\"nextPageToken\":\"repetida\",\"files\":[]}",MediaType.APPLICATION_JSON));
  server.expect(queryParam("pageToken","repetida"))
   .andRespond(withSuccess("{\"nextPageToken\":\"repetida\",\"files\":[]}",MediaType.APPLICATION_JSON));
  assertThrows(IllegalStateException.class,()->c.listarDocumentos("token","raiz"));server.verify();
 }
 @Test void baixaBinarioEExportaDocumentoGoogleEmWord(){
  var c=controller();
  var arquivo=new GoogleDriveController.DocumentoDrive("arquivo","Arquivo.pdf","application/pdf",List.of("raiz"),"1",null,3,false);
  server.expect(queryParam("alt","media")).andExpect(header("Authorization","Bearer token"))
   .andRespond(withSuccess(new byte[]{1,2,3},MediaType.APPLICATION_OCTET_STREAM));
  var documento=new GoogleDriveController.DocumentoDrive("documento","Ata","application/vnd.google-apps.document",List.of("raiz"),"1",null,0,false);
  server.expect(requestTo(containsString("/documento/export?")))
   .andExpect(parametro("mimeType","application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
   .andRespond(withSuccess(new byte[]{4,5},MediaType.APPLICATION_OCTET_STREAM));
  assertArrayEquals(new byte[]{1,2,3},c.baixarDocumento("token",arquivo));
  assertArrayEquals(new byte[]{4,5},c.baixarDocumento("token",documento));assertEquals("Ata.docx",documento.nomeLocal());server.verify();
 }
 @Test void falhaDeAutorizacaoENaoSuportadosNaoGeramArquivoVazio(){
  var c=controller();var arquivo=new GoogleDriveController.DocumentoDrive("arquivo","A.pdf","application/pdf",List.of("raiz"),"1",null,1,false);
  server.expect(queryParam("alt","media")).andRespond(withStatus(HttpStatus.FORBIDDEN));
  assertThrows(IllegalStateException.class,()->c.baixarDocumento("token",arquivo));
  var atalho=new GoogleDriveController.DocumentoDrive("atalho","Atalho","application/vnd.google-apps.shortcut",List.of("raiz"),"1",null,0,false);
  assertFalse(atalho.suportado());assertThrows(IllegalArgumentException.class,()->c.baixarDocumento("token",atalho));server.verify();
 }
}
