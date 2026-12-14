package com.cdwy.permission.reactive;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.cdwy.permission.reactive.domain.IdentityRepository;
import com.cdwy.permission.reactive.domain.IdentityRepository.Application;
import com.cdwy.permission.reactive.domain.IdentityRepository.Edge;
import com.cdwy.permission.reactive.domain.IdentityRepository.Permission;
import com.cdwy.permission.reactive.domain.IdentityRepository.Role;
import com.cdwy.permission.reactive.domain.IdentityRepository.SignedLink;
import com.cdwy.permission.reactive.domain.Integrity;
import com.cdwy.permission.reactive.domain.RichRoleGraph;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

/** R5：领域聚合自行协作，并隔离响应式服务的运行依赖。 */
class RichRoleGraphTest {
  @Test
  void r5WalksSharedInheritedRoleOnceAndIgnoresBadAssignment() {
    IdentityRepository repository = mock(IdentityRepository.class);
    Integrity integrity = mock(Integrity.class);
    when(repository.assigned(7)).thenReturn(Flux.just(new SignedLink(1, 7, 1, "good"),
        new SignedLink(2, 7, 2, "good"), new SignedLink(3, 7, 3, "bad")));
    when(integrity.valid("good", "sys_user_role", 1L, 7L, 1L)).thenReturn(true);
    when(integrity.valid("good", "sys_user_role", 2L, 7L, 2L)).thenReturn(true);
    when(repository.roles(Set.of(1L, 2L))).thenReturn(Flux.just(new Role(1, "first", true), new Role(2, "second", true)));
    when(repository.inheritance(Set.of(1L, 2L))).thenReturn(Flux.just(new Edge(1, 4), new Edge(2, 4)));
    when(repository.roles(Set.of(4L))).thenReturn(Flux.just(new Role(4, "shared", true)));
    when(repository.inheritance(Set.of(4L))).thenReturn(Flux.empty());
    when(repository.permissions(5L)).thenReturn(Flux.just(new Permission(10, 5, "parent", "Parent", "MENU", "/", null, true),
        new Permission(11, 5, "child", "Child", "BUTTON", null, 10L, true)));
    when(repository.grants(Set.of(1L, 2L, 4L), 5L)).thenReturn(Flux.just(new SignedLink(8, 4, 11, "good")));
    when(integrity.valid("good", "sys_role_permission", 8L, 4L, 11L)).thenReturn(true);

    StepVerifier.create(new RichRoleGraph(repository, integrity).access(7, new Application(5, "course", true)))
        .assertNext(access -> {
          assertEquals(List.of("first", "shared", "second"), access.roles());
          assertEquals(Set.of(11L), access.grantedIds());
          assertFalse(access.menu(5L).getFirst().granted());
          assertTrue(access.menu(5L).getFirst().children().getFirst().granted());
        }).verifyComplete();
    verify(repository).roles(Set.of(4L));
  }

  @Test
  void r5ProductionSourcesAvoidBlockingApisAndKeepStorageOutOfDomainAndHttp() throws Exception {
    Path source = Path.of("src/main/java/com/cdwy/permission/reactive");
    Pattern blocking = Pattern.compile("\\.\\s*(block|blockFirst|blockLast)\\s*\\(|java\\.sql\\.|jakarta\\.persistence\\.");
    try (Stream<Path> files = Files.walk(source)) {
      for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
        String java = Files.readString(file);
        assertFalse(blocking.matcher(java).find(), file.toString());
        if (file.startsWith(source.resolve("api")) || file.startsWith(source.resolve("domain"))) {
          assertFalse(java.contains("org.springframework.r2dbc") || java.contains("io.r2dbc")
              || java.contains("permission.reactive.infrastructure"), file.toString());
        }
      }
    }
    for (String aggregate : List.of("RichAccount", "RichApplication", "RichRoleGraph")) {
      assertTrue(Files.readString(source.resolve("domain").resolve(aggregate + ".java"))
          .contains("private final IdentityRepository repository;"), aggregate);
    }
  }
}
