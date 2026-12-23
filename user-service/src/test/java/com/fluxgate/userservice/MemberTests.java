package com.fluxgate.userservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.List;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.Test;

class MemberTests extends AbstractIntegrationTest {

    @Test
    void membersCanReadButNotChange() throws Exception {
        var owner = signup();
        var member = addMember(owner, "MEMBER");

        for (String path : List.of("/api/me", "/api/members", "/api/api-keys", "/api/routes")) {
            assertThat(send(as(member, get(path))).getStatus()).as(path).isEqualTo(200);
        }
        assertThat(send(as(member, json(post("/api/routes"), routeJson("/orders", PUBLIC_URL)))).getStatus())
                .isEqualTo(403);
        assertThat(send(as(member, json(post("/api/api-keys"), "{\"name\":\"k\"}"))).getStatus()).isEqualTo(403);
        assertThat(send(as(member, delete("/api/members/" + id(owner)))).getStatus()).isEqualTo(403);
    }

    @Test
    void removingAMemberEndsTheirSessionsAtOnce() throws Exception {
        var owner = signup();
        var member = addMember(owner, "MEMBER");
        String memberId = id(member);

        assertThat(send(as(owner, delete("/api/members/" + memberId))).getStatus()).isEqualTo(204);

        assertThat(jdbc.queryForObject(
                "select count(*) from users.refresh_tokens where user_id = ?::uuid and revoked_at is null",
                Integer.class, memberId)).isZero();
        assertThat(send(post("/api/auth/refresh").cookie(member.refreshCookie())).getStatus()).isEqualTo(401);
        assertThat(send(as(member, get("/api/me"))).getStatus()).isEqualTo(401);
        assertThat(send(json(post("/api/auth/login"),
                "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(member.email(), PASSWORD))).getStatus())
                .isEqualTo(401);
        assertThat(send(as(owner, delete("/api/members/" + memberId))).getStatus()).isEqualTo(404);
        // The address can be invited again
        assertThat(send(as(owner, json(post("/api/members"),
                "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(member.email(), PASSWORD)))).getStatus())
                .isEqualTo(201);
    }

    @Test
    void theLastOwnerCannotBeRemoved() throws Exception {
        var owner = signup();

        var response = send(as(owner, delete("/api/members/" + id(owner))));

        assertThat(response.getStatus()).isEqualTo(409);
        assertThat(send(as(owner, get("/api/me"))).getStatus()).isEqualTo(200);
    }

    @Test
    void ownersRemovingEachOtherAtOnceLeaveOne() throws Exception {
        var first = signup();
        var second = addMember(first, "OWNER");
        String firstId = id(first);
        String secondId = id(second);
        Callable<Integer> removeSecond = () -> send(as(first, delete("/api/members/" + secondId))).getStatus();
        Callable<Integer> removeFirst = () -> send(as(second, delete("/api/members/" + firstId))).getStatus();

        var statuses = concurrently(List.of(removeSecond, removeFirst));

        assertThat(statuses).containsOnlyOnce(204);
        assertThat(jdbc.queryForObject("""
                select count(*) from users.users
                where id in (?::uuid, ?::uuid) and removed_at is null""", Integer.class, firstId, secondId))
                .isEqualTo(1);
    }

    private String id(Account account) {
        return jdbc.queryForObject("select id from users.users where email = ? and removed_at is null",
                String.class, account.email());
    }
}
