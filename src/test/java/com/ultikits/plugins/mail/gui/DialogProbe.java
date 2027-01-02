package com.ultikits.plugins.mail.gui;

import com.ultikits.ultitools.ui.*;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Drive the explicit plain version, including delayed entity callbacks and cancellation. */
final class DialogProbe {
    final UiService ui = mock(UiService.class);
    Choice<?> choice;
    Layout<?> layout;
    CompletableFuture<UiResult<Ack>> result;
    private UiPage<Object, Object> flow;
    private Object state;

    @SuppressWarnings("unchecked")
    DialogProbe() {
        when(ui.page(any(), any(UiPage.class))).thenAnswer(call -> {
            flow = call.getArgument(1);
            result = new CompletableFuture<>();
            UiSession<Ack> session = mock(UiSession.class);
            when(session.isOpen()).thenAnswer(ignore -> !result.isDone());
            when(session.result()).thenReturn(result);
            display(flow.initial());
            return session;
        });
    }

    private void display(Object next) {
        state = next;
        layout = (Layout<?>) flow.view(state);
        choice = layout.fallback() instanceof Choice<?> plain ? plain : null;
    }

    /** The options of the plain dialog without the one that writes a mail, which comes first in the inbox. */
    List<?> options() {
        return choice.options().stream().filter(option -> !option.value().toString().startsWith("Write[")).toList();
    }

    /** The button that leaves the plain dialog. */
    String leave(com.ultikits.plugins.mail.utils.TestMessages messages) {
        return com.ultikits.plugins.mail.utils.TestMessages.plainOf(flow.labels().cancel(), messages);
    }

    void select(int index) {
        selectAction(((com.ultikits.ultitools.ui.ChoiceOption<?>) options().get(index)).value());
    }

    void selectAction(Object action) {
        flow.on(state, action).thenAccept(next -> next.ifPresentOrElse(this::display,
                () -> result.complete(new UiResult.Completed<>(Ack.ACK))));
    }
}
