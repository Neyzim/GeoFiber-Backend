package com.geofiber.geofiber_backend.security;

import com.geofiber.geofiber_backend.enums.user.UserRoleEnum;
import com.geofiber.geofiber_backend.support.IntegrationTest;
import com.geofiber.geofiber_backend.support.NetworkFixtures;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A rede é do provedor: qualquer técnico ou administrador altera o que outra pessoa criou (RT-15). */
class SharedNetworkWriteIT extends IntegrationTest {
    private static final String LOCATION = "{\"longitude\":-46.62,\"latitude\":-23.54}";
    private static final String LINE = "[{\"longitude\":-46.63,\"latitude\":-23.55},{\"longitude\":-46.62,\"latitude\":-23.54}]";

    @Autowired
    private MockMvc mockMvc;

    private UUID ownerId;
    private String ownerToken;
    private String otherToken;

    @BeforeEach
    void twoMembers() {
        ownerId = newUser("Dona", "dona@teste.com", "senha-dona-123", tenantId, UserRoleEnum.MEMBER);
        UUID other = newUser("Outra", "outra@teste.com", "senha-outra-123", tenantId, UserRoleEnum.MEMBER);
        ownerToken = tokenFor(ownerId, tenantId, UserRoleEnum.MEMBER);
        otherToken = tokenFor(other, tenantId, UserRoleEnum.MEMBER);
    }

    @Test
    void otherMemberUpdatesAndDeletesBox() throws Exception {
        UUID box = boxOf(ownerToken, "CTO-DONA");

        send(HttpMethod.PUT, "/api/v1/boxes/" + box, otherToken, boxBody("CTO-ALTERADA"))
            .andExpect(status().isOk());
        send(HttpMethod.DELETE, "/api/v1/boxes/" + box, otherToken, null)
            .andExpect(status().isNoContent());
    }

    @Test
    void otherMemberDeletesCable() throws Exception {
        UUID cable = cableOf(ownerToken);

        send(HttpMethod.DELETE, "/api/v1/cables/" + cable, otherToken, null)
            .andExpect(status().isNoContent());
    }

    @Test
    void otherMemberAddsTrayToBox() throws Exception {
        UUID box = boxOf(ownerToken, "CTO-FILHOS");

        send(HttpMethod.POST, "/api/v1/boxes/" + box + "/trays", otherToken,
            "{\"trayNumber\":1,\"capacity\":12}")
            .andExpect(status().isCreated());
    }

    @Test
    void adminEditsMemberBox() throws Exception {
        UUID box = boxOf(ownerToken, "CTO-DA-DONA");

        send(HttpMethod.PUT, "/api/v1/boxes/" + box, token, boxBody("CTO-DO-ADMIN"))
            .andExpect(status().isOk());
    }

    @Test
    void memberEditsBoxOfDeactivatedUser() throws Exception {
        UUID box = boxOf(ownerToken, "CTO-DE-QUEM-SAIU");
        send(HttpMethod.PATCH, "/api/v1/users/" + ownerId + "/active", token, "{\"active\":false}")
            .andExpect(status().isOk());

        send(HttpMethod.PUT, "/api/v1/boxes/" + box, otherToken, boxBody("CTO-ASSUMIDA"))
            .andExpect(status().isOk());
    }

    @Test
    void otherMemberSplicesCablesTheyDidNotCreate() throws Exception {
        NetworkFixtures fx = new NetworkFixtures(mockMvc, ownerToken);
        UUID ceo = fx.box("CEO", null, 1);
        fx.tray(ceo, 1, 12);
        UUID input = fiberOfAttachedCable(fx, ceo);
        UUID output = fiberOfAttachedCable(fx, ceo);

        send(HttpMethod.POST, "/api/v1/boxes/" + ceo + "/splices", otherToken,
            "{\"trayNumber\":1,\"inputFiberId\":\"" + input + "\",\"outputFiberId\":\"" + output + "\"}")
            .andExpect(status().isCreated());
    }

    private static UUID fiberOfAttachedCable(NetworkFixtures fx, UUID box) {
        UUID cable = fx.cable(12);
        fx.attachToBox(cable, box);
        return fx.fiber(fx.tube(cable, 1, 12), 1, 1);
    }

    private UUID boxOf(String token, String name) throws Exception {
        String body = send(HttpMethod.POST, "/api/v1/boxes", token, boxBody(name))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.id"));
    }

    private UUID cableOf(String token) throws Exception {
        String body = send(HttpMethod.POST, "/api/v1/cables", token,
            "{\"name\":\"CABO-DONO\",\"role\":\"FEEDER\",\"fiberCapacity\":12,\"coordinates\":" + LINE + "}")
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.id"));
    }

    private static String boxBody(String name) {
        return "{\"name\":\"" + name + "\",\"type\":\"CTO\",\"location\":" + LOCATION + "}";
    }

    private ResultActions send(HttpMethod method, String url, String token, String body) throws Exception {
        var builder = request(method, url).header("Authorization", "Bearer " + token);
        if (body != null) {
            builder = builder.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mockMvc.perform(builder);
    }
}
