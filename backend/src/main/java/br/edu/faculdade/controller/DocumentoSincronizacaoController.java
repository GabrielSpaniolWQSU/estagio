package br.edu.faculdade.controller;

import br.edu.faculdade.service.GoogleDriveConteudoService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@CrossOrigin(origins={"http://localhost:4200","http://127.0.0.1:4200"},allowCredentials="true")
@RequiredArgsConstructor
public class DocumentoSincronizacaoController {
 private final AuthController auth;
 private final GoogleDriveConteudoService sincronizacao;
 public record Situacao(String mensagem,long revisao,boolean processando) {}
 @GetMapping({"/api/documentos/sincronizacao","/api/atas-atividades/sincronizacao"})
 public Situacao status(HttpServletRequest request){
  long usuario=auth.exigirUsuario(request).getId();
  return new Situacao(sincronizacao.status(usuario),sincronizacao.revisao(usuario),sincronizacao.processando(usuario));
 }
 @PostMapping("/api/documentos/sincronizacao")
 public Situacao atualizar(HttpServletRequest request){
  long usuario=auth.exigirUsuario(request).getId();sincronizacao.solicitar(usuario);return status(request);
 }
}
