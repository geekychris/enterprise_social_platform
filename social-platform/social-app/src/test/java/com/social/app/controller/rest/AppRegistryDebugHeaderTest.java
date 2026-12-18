package com.social.app.controller.rest;

import com.social.app.service.AppService;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SOCENT-5 review: the app registry used to take the acting user from X-Debug-User-Id in every profile,
 * so a signed-in member could install apps as, or list the installations of, any other user.
 * Only the signed-in user counts; the debug header is DebugAuthFilter's job under local-auth.
 */
class AppRegistryDebugHeaderTest {

    private final AppService apps = Mockito.mock(AppService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new AppRegistryController(apps)).build();

    @Test
    void installWithOnlyTheDebugHeaderIs401() throws Exception {
        mvc.perform(post("/api/app-registry/install").contentType("application/json")
                        .content("{\"appId\":1,\"installType\":\"USER\",\"targetId\":1}")
                        .header("X-Debug-User-Id", "1"))
                .andExpect(status().isUnauthorized());
        verify(apps, never()).installApp(anyLong(), anyString(), anyLong(), anyLong());
    }

    @Test
    void debugHeaderDoesNotChangeTheSignedInUser() throws Exception {
        when(apps.getInstallationsByUser(7L)).thenReturn(List.of());
        mvc.perform(get("/api/app-registry/my-installations")
                        .principal(new UsernamePasswordAuthenticationToken(7L, null, List.of()))
                        .header("X-Debug-User-Id", "1"))
                .andExpect(status().isOk());
        verify(apps).getInstallationsByUser(7L);
        verify(apps, never()).getInstallationsByUser(1L);
    }
}
