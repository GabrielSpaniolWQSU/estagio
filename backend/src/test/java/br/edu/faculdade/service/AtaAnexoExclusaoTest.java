package br.edu.faculdade.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

class AtaAnexoExclusaoTest {
 @TempDir Path temp;
 @Test void removeAnexoSemApagarConteudoCompartilhadoOuDeOutraConta()throws Exception{
  var storage=new AtaAnexoStorageService(new ObjectMapper(),temp);
  var arquivo=new MockMultipartFile("arquivo","ata.txt","text/plain","mesmo conteúdo".getBytes());
  storage.salvar(1,10,arquivo);storage.salvar(1,11,arquivo);storage.salvar(2,10,arquivo);
  var conteudo=storage.conteudo(1,storage.listar(1).getFirst());
  var outraConta=storage.conteudo(2,storage.listar(2).getFirst());
  storage.remover(1,10);
  assertEquals(1,storage.listar(1).size());assertTrue(Files.exists(conteudo));
  assertFalse(Files.exists(temp.resolve("1/10.json")));
  storage.remover(1,11);
  assertTrue(storage.listar(1).isEmpty());assertFalse(Files.exists(conteudo));assertTrue(Files.exists(outraConta));
  assertEquals(1,storage.listar(2).size());
 }
}
