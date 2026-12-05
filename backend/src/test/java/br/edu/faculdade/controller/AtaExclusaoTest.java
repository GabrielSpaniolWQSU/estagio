package br.edu.faculdade.controller;

import br.edu.faculdade.service.*;
import br.edu.faculdade.model.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import java.time.LocalDate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AtaExclusaoTest {
 @Test void administradorCoordenadorEProfessorExcluemProprioRegistroEAnexo()throws Exception{
  for(var perfil:List.of(Perfil.ADMIN,Perfil.COORDENADOR,Perfil.PROFESSOR)){
   var auth=mock(AuthController.class);var registros=mock(AtaRegistroService.class);
   var anexos=mock(AtaAnexoStorageService.class);var drive=mock(GoogleDriveConteudoService.class);
   var request=new MockHttpServletRequest();
   when(auth.exigirUsuario(request)).thenReturn(new Usuario(7L,"Conta","conta@teste","",perfil,true));
   when(registros.listar(7)).thenReturn(List.of(new AtaRegistroService.Registro(99L,"ATA","Ata","Texto",LocalDate.now(),"ata.docx")));
   new AtaRegistroController(auth,registros,anexos,drive).excluir(99,request);
   var ordem=inOrder(anexos,registros,drive);
   ordem.verify(anexos).remover(7,99);ordem.verify(registros).remover(7,99);ordem.verify(drive).exclusaoPendente(7);
  }
 }
 @Test void gerenciadorNaoPodeExcluir()throws Exception{
  for(var perfil:List.of(Perfil.GERENCIADOR_CERTIFICADOS)){
   var auth=mock(AuthController.class);var registros=mock(AtaRegistroService.class);
   var anexos=mock(AtaAnexoStorageService.class);var drive=mock(GoogleDriveConteudoService.class);
   var request=new MockHttpServletRequest();when(auth.exigirUsuario(request)).thenReturn(new Usuario(7L,"Conta","conta@teste","",perfil,true));
   var controller=new AtaRegistroController(auth,registros,anexos,drive);
   assertEquals(403,assertThrows(ResponseStatusException.class,()->controller.excluir(99,request)).getStatusCode().value());
   verifyNoInteractions(registros,anexos,drive);
  }
 }
 @Test void naoExcluiRegistroDeOutraContaNemRessuscitaAnexo()throws Exception{
  var auth=mock(AuthController.class);var registros=mock(AtaRegistroService.class);
  var anexos=mock(AtaAnexoStorageService.class);var drive=mock(GoogleDriveConteudoService.class);
  var request=new MockHttpServletRequest();when(auth.exigirUsuario(request)).thenReturn(new Usuario(7L,"Conta","conta@teste","",Perfil.PROFESSOR,true));
  when(registros.listar(7)).thenReturn(List.of());
  var controller=new AtaRegistroController(auth,registros,anexos,drive);
  assertEquals(404,assertThrows(ResponseStatusException.class,()->controller.excluir(99,request)).getStatusCode().value());
  var anexoController=new AtaAnexoController(auth,anexos,drive,registros);
  assertEquals(404,assertThrows(ResponseStatusException.class,()->anexoController.salvar(99,new MockMultipartFile("arquivo","a.txt","text/plain",new byte[]{1}),7,request)).getStatusCode().value());
  verifyNoInteractions(anexos,drive);verify(registros,never()).remover(anyLong(),anyLong());
 }
}
