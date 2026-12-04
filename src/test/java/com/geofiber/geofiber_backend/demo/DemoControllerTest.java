package com.geofiber.geofiber_backend.demo;

import com.geofiber.geofiber_backend.controllers.demo.DemoController;
import com.geofiber.geofiber_backend.security.CurrentUserProvider;
import com.geofiber.geofiber_backend.services.demo.DemoService;
import com.geofiber.geofiber_backend.services.demo.DemoSettings;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class DemoControllerTest {
    @Test
    void disabledReportsFalseAndRefusesSessions() {
        DemoService service = mock(DemoService.class);
        DemoController controller = new DemoController(new DemoSettings(false), service, new CurrentUserProvider());

        assertThat(controller.status().enabled()).isFalse();
        assertThatThrownBy(() -> controller.start(mock(HttpServletRequest.class)))
            .isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        verifyNoInteractions(service);
    }
}
