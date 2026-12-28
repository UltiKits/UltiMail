package com.ultikits.plugins.mail.gui;

import com.ultikits.ultitools.ui.Choice;
import com.ultikits.ultitools.ui.UiResult;
import com.ultikits.ultitools.ui.UiService;
import com.ultikits.ultitools.ui.UiSession;
import java.util.concurrent.CompletableFuture;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 7.8 testkit has no dialog driver. Complete the same stages as UiService. */
final class DialogProbe {
    final UiService ui = mock(UiService.class);
    Choice<?> choice;
    CompletableFuture<UiResult<Object>> result;

    @SuppressWarnings("unchecked")
    DialogProbe() {
        when(ui.show(any(), any(Choice.class))).thenAnswer(call -> {
            choice = call.getArgument(1);
            result = new CompletableFuture<>();
            UiSession<Object> session = mock(UiSession.class);
            when(session.result()).thenReturn(result);
            return session;
        });
    }

    void select(int index) {
        result.complete(new UiResult.Completed<>(choice.options().get(index).value()));
    }
}
