package com.capstone.itemsplit.room;

import com.capstone.itemsplit.assignment.*;
import com.capstone.itemsplit.auth.JwtTokenProvider;
import com.capstone.itemsplit.item.*;
import com.capstone.itemsplit.ocr.*;
import com.capstone.itemsplit.receipt.*;
import com.capstone.itemsplit.settlement.SettlementSnapshotService;
import com.capstone.itemsplit.storage.*;
import com.capstone.itemsplit.user.*;
import jakarta.persistence.EntityManager;
import java.util.*;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:room-access-security;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles({"test", "ocr-demo"})
@Transactional
class RoomAccessSecurityTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired RoomRepository rooms;
    @Autowired RoomMemberRepository members;
    @Autowired ReceiptRepository receipts;
    @Autowired ReceiptImageRepository images;
    @Autowired ItemRepository items;
    @Autowired AssignmentRepository assignments;
    @Autowired OcrJobRepository jobs;
    @Autowired OcrDraftRepository drafts;
    @Autowired OcrJobImageRepository jobImages;
    @Autowired RoomInviteTokenRepository inviteTokens;
    @Autowired JwtTokenProvider tokens;
    @Autowired SettlementSnapshotService settlements;
    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean StorageService storage;
    @MockitoBean LocalReadUrls readUrls;

    Fixture own;
    Fixture other;
    String bearer;

    @BeforeEach
    void fixtures() {
        own = fixture("own");
        other = fixture("private-other");
        bearer = "Bearer " + tokens.createAccessToken(own.user()).accessToken();
        em.flush();
    }

    record Fixture(User user, Room room, RoomMember member, Receipt receipt, Item item,
                   Receipt imageReceipt, ReceiptImage image, OcrJob job, long snapshotId, long transferId) { }

    Fixture fixture(String name) {
        User user = users.save(User.create(UUID.randomUUID() + "@example.com", "encoded", name));
        Room room = rooms.save(Room.create(name, user));
        RoomMember owner = members.save(RoomMember.create(room, user));
        RoomMember member = members.save(RoomMember.createManual(room, name + "-manual"));
        Receipt receipt = receipts.save(Receipt.createManual(room, name + "-receipt", owner, null));
        Item item = items.save(Item.create(receipt, name + "-item", 1000, 1));
        assignments.save(Assignment.create(item, member));
        em.flush();
        var preview = settlements.preview(room.getId(), user.getId());
        var snapshot = settlements.confirm(room.getId(), user.getId(),
            new SettlementSnapshotService.ConfirmRequest(UUID.randomUUID().toString(), preview.previewToken())).snapshot();
        long snapshotId = snapshot.snapshotId();
        settlements.reopen(room.getId(), snapshotId, user.getId());
        Receipt imageReceipt = receipts.save(Receipt.createImageUpload(room, name + "-image", user, owner));
        ReceiptImage image = images.save(ReceiptImage.create(imageReceipt, 1,
            new StorageService.StoredFile("receipts/" + room.getId() + "/private.png", "private.png", "image/png", 64)));
        OcrJob job = jobs.save(OcrJob.create(imageReceipt, "fixture", user.getId(), "FAKE_CLOVA_RECEIPT"));
        drafts.save(OcrDraft.create(job));
        jobImages.save(OcrJobImage.create(job, image));
        return new Fixture(user, room, member, receipt, item, imageReceipt, image, job, snapshotId, snapshot.transfers().getFirst().transferId());
    }

    record Request(String method, String path, String body) {
        @Override public String toString() { return method + " " + path; }
    }
    static Request req(String method, String path, String body) { return new Request(method, path, body); }
    static final String ITEM = "{\"name\":\"changed\",\"price\":1000,\"quantity\":1}";
    static final String CONTENTS = "{\"name\":\"changed\",\"items\":[{\"name\":\"new\",\"price\":1000,\"quantity\":1,\"memberIds\":[],\"excludedFromSettlement\":false}]}";

    static Stream<Request> childRequests() {
        return Stream.of(
            req("GET", "/receipts/{receipt}", null),
            req("PUT", "/receipts/{receipt}", "{\"name\":\"changed\"}"),
            req("DELETE", "/receipts/{receipt}", null),
            req("PUT", "/receipts/{receipt}/contents", CONTENTS),
            req("POST", "/receipts/{receipt}/items", ITEM),
            req("PUT", "/receipts/{receipt}/items/{item}", ITEM),
            req("DELETE", "/receipts/{receipt}/items/{item}", null),
            req("GET", "/receipts/{receipt}/items/{item}/assignees", null),
            req("PUT", "/receipts/{receipt}/items/{item}/assignees", "{\"memberIds\":[]}"),
            req("PUT", "/members/{member}", "{\"nickname\":\"changed\"}"),
            req("DELETE", "/members/{member}", null),
            req("GET", "/receipts/{imageReceipt}/images", null),
            req("UPLOAD", "/receipts/{imageReceipt}/images", null),
            req("POST", "/receipts/{imageReceipt}/ocr/jobs", "{\"requestId\":\"attack\"}"),
            req("GET", "/receipts/{imageReceipt}/ocr/jobs/latest", null),
            req("GET", "/receipts/{imageReceipt}/ocr/jobs/{job}", null),
            req("POST", "/receipts/{imageReceipt}/ocr/jobs/{job}/images/{image}/retry", null),
            req("PUT", "/receipts/{imageReceipt}/ocr/jobs/{job}/draft", "{\"revision\":0,\"coveredImageIds\":[],\"items\":[]}"),
            req("POST", "/receipts/{imageReceipt}/ocr/jobs/{job}/draft/apply", "{\"revision\":0,\"reviewConfirmed\":true}"),
            req("GET", "/settlement-snapshots/{snapshot}", null),
            req("POST", "/settlement-snapshots/{snapshot}/reopen", null),
            req("POST", "/settlement-snapshots/{snapshot}/share-token", null),
            req("PUT", "/settlement-snapshots/{snapshot}/transfers/{transfer}/completion", "{\"completed\":true}")
        );
    }

    static Stream<Request> outsiderRequests() {
        return Stream.concat(childRequests(), Stream.of(
            req("GET", "/members", null), req("GET", "/receipts", null),
            req("GET", "/settlements", null), req("GET", "/settlement-state", null),
            req("GET", "/settlements/confirmation-preview", null),
            req("DELETE", "", null),
            req("POST", "/members/manual", "{\"nickname\":\"changed\"}"),
            req("POST", "/invite-token", null), req("POST", "/share-token", null),
            req("UPLOAD", "/receipts/image", null),
            req("POST", "/settlement-snapshots", "{\"requestId\":\"attack\",\"previewToken\":\"invalid\"}"),
            req("POST", "/receipts/manual", CONTENTS.substring(0, CONTENTS.length()-1) + ",\"requestId\":\"attack\"}")
        ));
    }

    @ParameterizedTest(name = "outsider: {0}") @MethodSource("outsiderRequests")
    void outsiderCannotReadOrMutateAnotherRoom(Request request) throws Exception {
        deny(request, other.room().getId(), other, 403);
    }

    @ParameterizedTest(name = "mixed room path: {0}") @MethodSource("childRequests")
    void ownRoomPathCannotAccessForeignResourcesEvenWhenMemberOfBothRooms(Request request) throws Exception {
        // Membership of both rooms must not weaken the parent-child scope check.
        members.save(RoomMember.create(other.room(), own.user()));
        em.flush();
        deny(request, own.room().getId(), other, 404);
    }

    @Test
    void foreignItemCannotBeUsedWithOwnReceipt() throws Exception {
        for (Request request : childRequests().filter(r -> r.path().contains("{item}")).toList()) {
            deny(new Request(request.method(), request.path().replace("{receipt}", own.receipt().getId().toString()),
                request.body()), own.room().getId(), other, 404);
        }
    }

    @Test
    void foreignItemInContentsBodyIsRejected() throws Exception {
        String body = CONTENTS.replace("\"name\":\"new\"", "\"itemId\":" + other.item().getId() + ",\"name\":\"new\"");
        deny(req("PUT", "/receipts/{receipt}/contents", body), own.room().getId(), own, 400);
    }

    @Test
    void inviteTokenCannotClaimMemberOfAnotherRoom() throws Exception {
        String token = UUID.randomUUID().toString();
        inviteTokens.save(RoomInviteToken.create(other.room(), token, java.time.LocalDateTime.now().plusDays(1)));
        var before = databaseState();
        mvc.perform(post("/api/rooms/join").param("token", token).param("memberId", own.member().getId().toString())
                .header("Authorization", bearer)).andExpect(status().isNotFound());
        assertThat(databaseState()).isEqualTo(before);
        verifyNoInteractions(storage, readUrls);
    }

    @Test
    void foreignImageCannotBeRetriedThroughOwnJob() throws Exception {
        String path = "/receipts/{imageReceipt}/ocr/jobs/{job}/images/" + other.image().getId() + "/retry";
        deny(req("POST", path, null), own.room().getId(), own, 404);
    }

    @Test
    void foreignTransferCannotBeChangedThroughOwnSnapshot() throws Exception {
        String path = "/settlement-snapshots/{snapshot}/transfers/" + other.transferId() + "/completion";
        deny(req("PUT", path, "{\"completed\":true}"), own.room().getId(), own, 404);
    }

    @Test
    void foreignMemberCannotBePayerOrAssignee() throws Exception {
        String member = other.member().getId().toString();
        deny(req("PUT", "/receipts/{receipt}", "{\"name\":\"changed\",\"payerMemberId\":" + member + "}"), own.room().getId(), own, 400);
        deny(req("PUT", "/receipts/{receipt}/items/{item}/assignees", "{\"memberIds\":[" + member + "]}"), own.room().getId(), own, 400);
        deny(req("PUT", "/receipts/{receipt}/contents", CONTENTS.replace("\"memberIds\":[]", "\"memberIds\":[" + member + "]")), own.room().getId(), own, 400);
    }

    @Test
    void foreignJobCannotBeUsedWithOwnImageReceipt() throws Exception {
        for (Request request : childRequests().filter(r -> r.path().contains("{job}")).toList()) {
            deny(new Request(request.method(), request.path().replace("{imageReceipt}", own.imageReceipt().getId().toString()),
                request.body()), own.room().getId(), other, 404);
        }
    }

    @Test
    void legitimateMemberReadsOwnDataAndOnlyOwnRoomList() throws Exception {
        mvc.perform(get("/api/rooms").header("Authorization", bearer))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.rooms.length()").value(1))
            .andExpect(jsonPath("$.data.rooms[0].roomId").value(own.room().getId()));
        mvc.perform(get("/api/rooms/" + own.room().getId() + "/receipts/" + own.receipt().getId())
                .header("Authorization", bearer)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.receiptId").value(own.receipt().getId()));
    }

    @Test
    void legitimateMemberCanRenameOwnManualMember() throws Exception {
        mvc.perform(put("/api/rooms/" + own.room().getId() + "/members/" + own.member().getId())
                .header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON).content("{\"nickname\":\"updated-own\"}"))
            .andExpect(status().isOk());
        em.flush();
        em.clear();
        assertThat(members.findById(own.member().getId()).orElseThrow().getDisplayName()).isEqualTo("updated-own");
        assertThat(members.findById(other.member().getId()).orElseThrow().getDisplayName()).isEqualTo("private-other-manual");
    }

    void deny(Request spec, Long roomId, Fixture target, int status) throws Exception {
        Map<String, List<Map<String, Object>>> before = databaseState();
        String path = "/api/rooms/" + roomId + spec.path()
            .replace("{receipt}", target.receipt().getId().toString()).replace("{item}", target.item().getId().toString())
            .replace("{member}", target.member().getId().toString()).replace("{imageReceipt}", target.imageReceipt().getId().toString())
            .replace("{job}", target.job().getId().toString()).replace("{image}", target.image().getId().toString())
            .replace("{snapshot}", Long.toString(target.snapshotId())).replace("{transfer}", Long.toString(target.transferId()));
        MockHttpServletRequestBuilder request;
        if (spec.method().equals("UPLOAD")) {
            byte[] png = Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aP1kAAAAASUVORK5CYII=");
            request = multipart(path).file(new MockMultipartFile("file", "receipt.png", "image/png", png));
        } else {
            request = request(HttpMethod.valueOf(spec.method()), path);
            if (spec.body() != null) request.contentType(MediaType.APPLICATION_JSON).content(spec.body());
        }
        String body = mvc.perform(request.header("Authorization", bearer)).andExpect(status().is(status))
            .andExpect(jsonPath("$.success").value(false)).andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain(other.user().getEmail(), other.receipt().getName(), other.image().getStoredPath());
        assertThat(databaseState()).isEqualTo(before);
        verifyNoInteractions(storage, readUrls);
    }

    Map<String, List<Map<String, Object>>> databaseState() {
        em.flush();
        var result = new LinkedHashMap<String, List<Map<String, Object>>>();
        for (String table : List.of("rooms", "room_members", "receipts", "items", "assignments", "receipt_images",
                "ocr_jobs", "ocr_drafts", "ocr_draft_items", "ocr_job_images", "room_invite_tokens", "room_share_tokens",
                "settlement_snapshots", "room_settlement_states", "settlement_transfers", "settlement_snapshot_share_tokens")) {
            result.put(table, jdbc.queryForList("SELECT * FROM " + table + " ORDER BY 1"));
        }
        return result;
    }
}
