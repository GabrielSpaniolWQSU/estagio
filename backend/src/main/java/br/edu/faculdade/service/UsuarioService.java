package br.edu.faculdade.service;

import br.edu.faculdade.dto.Dtos.UsuarioReq;
import br.edu.faculdade.model.*;
import org.springframework.stereotype.Service;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

@Service
public class UsuarioService {
 private final Map<Long,Usuario> usuarios=new ConcurrentHashMap<>();
 private final AtomicLong sequencia=new AtomicLong(1);
 public UsuarioService(){var id=sequencia.getAndIncrement();usuarios.put(id,new Usuario(id,"Coordenador","admin@faculdade.edu.br","Admin@123",Perfil.ADMIN,true));}
 public List<Usuario> listar(){return usuarios.values().stream().sorted(Comparator.comparing(Usuario::getId)).toList();}
 public Usuario criar(UsuarioReq r){validar(r);var id=sequencia.getAndIncrement();var u=new Usuario(id,r.nome(),r.email(),r.senha(),r.perfil(),r.ativo()==null||r.ativo());usuarios.put(id,u);return u;}
 public Usuario editar(Long id,UsuarioReq r){validar(r);var u=Optional.ofNullable(usuarios.get(id)).orElseThrow(()->new NoSuchElementException("Usuário não encontrado"));u.setNome(r.nome());u.setEmail(r.email());u.setPerfil(r.perfil());if(r.ativo()!=null)u.setAtivo(r.ativo());if(r.senha()!=null&&!r.senha().isBlank())u.setSenha(r.senha());return u;}
 private void validar(UsuarioReq r){if(r.nome()==null||r.nome().isBlank()||r.email()==null||r.email().isBlank()||r.perfil()==null)throw new IllegalArgumentException("Preencha nome, e-mail e perfil");}
}
