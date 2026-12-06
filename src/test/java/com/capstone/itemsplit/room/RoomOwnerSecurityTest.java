package com.capstone.itemsplit.room;

import com.capstone.itemsplit.assignment.*;
import com.capstone.itemsplit.auth.JwtTokenProvider;
import com.capstone.itemsplit.item.*;
import com.capstone.itemsplit.receipt.*;
import com.capstone.itemsplit.settlement.SettlementSnapshotService;
import com.capstone.itemsplit.user.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Owner-only authorization is checked independently from valid input/state and idempotency. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:room-owner-security;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class RoomOwnerSecurityTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired RoomRepository rooms;
    @Autowired RoomMemberRepository members;
    @Autowired ReceiptRepository receipts;
    @Autowired ItemRepository items;
    @Autowired AssignmentRepository assignments;
    @Autowired JwtTokenProvider tokens;
    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;

    User owner, guest;
    Room room;
    String base, previewToken;

    @BeforeEach
    void fixture() throws Exception {
        owner = users.save(User.create(UUID.randomUUID() + "@example.com", "encoded", "owner"));
        guest = users.save(User.create(UUID.randomUUID() + "@example.com", "encoded", "guest"));
        room = rooms.save(Room.create("owner-check", owner));
        var payer = members.save(RoomMember.create(room, owner));
        var debtor = members.save(RoomMember.create(room, guest));
        // Being an owner elsewhere does not grant ownership of the target room.
        var another = rooms.save(Room.create("guest-owned-room", guest));
        members.save(RoomMember.create(another, guest));
        var receipt = receipts.save(Receipt.createManual(room, "dinner", payer, null));
        var item = items.save(Item.create(receipt, "food", 1000, 1));
        assignments.save(Assignment.create(item, debtor));
        em.flush();
        base = "/api/rooms/" + room.getId();
        var preview = data(as(guest, get(base + "/settlements/confirmation-preview")).andExpect(status().isOk()));
        assertThat(preview.path("ready").asBoolean()).isTrue();
        previewToken = preview.path("previewToken").asText();
    }

    enum Action {
        CONFIRM, CONFIRM_REPLAY, REOPEN, REOPEN_REPLAY, COMPLETE, CANCEL_COMPLETION,
        SHARE, ROTATE_SHARE, DELETE_OPEN, DELETE_CONFIRMED
    }

    @ParameterizedTest @EnumSource(Action.class)
    void guestCannotPerformOwnerActionOrReplayOwnerRequest(Action action) throws Exception {
        JsonNode snapshot = null;
        if (action != Action.CONFIRM && action != Action.DELETE_OPEN) snapshot = confirm();
        String snapshotPath = snapshot == null ? "" : base + "/settlement-snapshots/" + snapshot.path("snapshotId").asLong();
        String completionPath = snapshot == null ? "" : snapshotPath + "/transfers/"
            + snapshot.path("transfers").get(0).path("transferId").asLong() + "/completion";
        if (action == Action.REOPEN_REPLAY) as(owner, post(snapshotPath + "/reopen")).andExpect(status().isOk());
        if (action == Action.CANCEL_COMPLETION) as(owner, put(completionPath).contentType(MediaType.APPLICATION_JSON)
            .content("{\"completed\":true}")).andExpect(status().isOk());
        if (action == Action.ROTATE_SHARE) as(owner, post(snapshotPath + "/share-token")).andExpect(status().isOk());

        MockHttpServletRequestBuilder request = switch (action) {
            case CONFIRM, CONFIRM_REPLAY -> confirmationRequest();
            case REOPEN, REOPEN_REPLAY -> post(snapshotPath + "/reopen");
            case COMPLETE -> put(completionPath).contentType(MediaType.APPLICATION_JSON).content("{\"completed\":true}");
            case CANCEL_COMPLETION -> put(completionPath).contentType(MediaType.APPLICATION_JSON).content("{\"completed\":false}");
            case SHARE, ROTATE_SHARE -> post(snapshotPath + "/share-token");
            case DELETE_OPEN, DELETE_CONFIRMED -> delete(base);
        };
        var before = state();
        // Authorization must use the signed principal and stored room owner, not client-supplied flags/IDs.
        request.param("owner", "true").param("userId", owner.getId().toString())
            .header("X-User-Id", owner.getId()).header("X-Role", "ADMIN");
        as(guest, request).andExpect(status().isForbidden()).andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
        assertThat(state()).isEqualTo(before);
    }

    @Test
    void ownerCanCompleteTheProtectedFlow() throws Exception {
        JsonNode snapshot = confirm();
        String snapshotPath = base + "/settlement-snapshots/" + snapshot.path("snapshotId").asLong();
        String completion = snapshotPath + "/transfers/" + snapshot.path("transfers").get(0).path("transferId").asLong() + "/completion";
        as(owner, put(completion).contentType(MediaType.APPLICATION_JSON).content("{\"completed\":true}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("COMPLETED"));
        as(owner, put(completion).contentType(MediaType.APPLICATION_JSON).content("{\"completed\":false}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("PENDING"));
        var first = data(as(owner, post(snapshotPath + "/share-token")).andExpect(status().isOk()));
        var next = data(as(owner, post(snapshotPath + "/share-token")).andExpect(status().isOk()));
        assertThat(next.path("token").asText()).isNotBlank().isNotEqualTo(first.path("token").asText());
        as(owner, post(snapshotPath + "/reopen")).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("OPEN"));
        as(owner, delete(base)).andExpect(status().isNoContent());
        em.flush();
        assertThat(rooms.existsById(room.getId())).isFalse();
    }

    @Test
    void guestRetainsReadAndExistingMemberPermissions() throws Exception {
        as(guest, post(base + "/invite-token")).andExpect(status().isOk());
        as(guest, post(base + "/share-token")).andExpect(status().isOk());
        JsonNode snapshot = confirm();
        as(guest, get(base + "/settlement-state")).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("CONFIRMED"));
        as(guest, get(base + "/settlement-snapshots/" + snapshot.path("snapshotId").asLong()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.snapshotId").value(snapshot.path("snapshotId").asLong()));
        as(guest, get(base + "/settlements/confirmation-preview")).andExpect(status().isOk());
    }

    private MockHttpServletRequestBuilder confirmationRequest() throws Exception {
        return post(base + "/settlement-snapshots").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(new SettlementSnapshotService.ConfirmRequest("owner-request", previewToken)));
    }
    private JsonNode confirm() throws Exception {
        return data(as(owner, confirmationRequest()).andExpect(status().isCreated()));
    }
    private ResultActions as(User user, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header("Authorization", "Bearer " + tokens.createAccessToken(user).accessToken()));
    }
    private JsonNode data(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString()).path("data");
    }
    private Map<String, List<Map<String, Object>>> state() {
        em.flush();
        var result = new LinkedHashMap<String, List<Map<String, Object>>>();
        for (String table : List.of("rooms", "room_members", "receipts", "items", "assignments", "settlement_snapshots",
                "room_settlement_states", "settlement_snapshot_members", "settlement_transfers", "settlement_snapshot_share_tokens")) {
            result.put(table, jdbc.queryForList("SELECT * FROM " + table + " ORDER BY 1"));
        }
        return result;
    }
}
