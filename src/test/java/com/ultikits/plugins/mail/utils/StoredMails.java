package com.ultikits.plugins.mail.utils;

import com.google.gson.Gson;
import com.ultikits.plugins.mail.entity.MailData;
import com.ultikits.ultitools.entities.WhereCondition;
import com.ultikits.ultitools.interfaces.DataOperator;

import org.mockito.invocation.InvocationOnMock;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;

/**
 * The mail table behind a mocked operator: reads return copies, {@code updateIf} writes only while its
 * conditions hold, and a single-column update leaves the other columns alone, as in every real store.
 */
public final class StoredMails {

    private static final Gson GSON = new Gson();

    private final List<MailData> tracked = new ArrayList<>();
    private Map<String, MailData> rows = new LinkedHashMap<>();
    private boolean gone;

    private StoredMails() {
    }

    /** Answers the operator's reads and flag writes from a new table. */
    public static StoredMails in(DataOperator<MailData> operator) {
        StoredMails mails = new StoredMails();
        lenient().doAnswer(mails::getById).when(operator).getById(any());
        lenient().doAnswer(mails::updateIf).when(operator).updateIf(any(MailData.class), any(WhereCondition[].class));
        lenient().doAnswer(mails::updateFlag).when(operator).update(anyString(), anyBoolean(), any());
        return mails;
    }

    /** Stores a copy of the mail as it is when the service first reads or writes its row. */
    public MailData track(MailData mail) {
        tracked.add(mail);
        return mail;
    }

    /** Stores a copy of the mail as it is now, replacing its row. */
    public void put(MailData mail) {
        rows.put(mail.getId(), copy(mail));
    }

    /** The stored row, or {@code null}. A copy: changing it changes nothing stored. */
    public MailData row(String id) {
        MailData row = find(id);
        return row == null ? null : copy(row);
    }

    /** From now on no mail is stored. */
    public void removeAll() {
        gone = true;
    }

    /** Puts back the rows as they were, as a rollback does. */
    public Runnable savepoint() {
        Map<String, MailData> saved = new LinkedHashMap<>();
        rows.forEach((id, row) -> saved.put(id, copy(row)));
        return () -> rows = saved;
    }

    public Object getById(InvocationOnMock call) {
        return row(call.getArgument(0));
    }

    public Object updateIf(InvocationOnMock call) {
        MailData written = call.getArgument(0);
        MailData row = find(written.getId());
        if (row == null) {
            return false;
        }
        for (Object argument : call.getRawArguments().length > 1 ? (Object[]) call.getRawArguments()[1] : new Object[0]) {
            WhereCondition expected = (WhereCondition) argument;
            if (!expected.getValue().equals(flag(row, expected.getColumn()))) {
                return false;
            }
        }
        put(written);
        return true;
    }

    public Object updateFlag(InvocationOnMock call) {
        MailData row = find(call.getArgument(2));
        if (row != null) {
            boolean value = call.getArgument(1);
            switch (call.<String>getArgument(0)) {
                case "read_status" -> row.setRead(value);
                case "commands_executed" -> row.setCommandsExecuted(value);
                default -> throw new IllegalArgumentException(call.toString());
            }
        }
        return null;
    }

    private MailData find(String id) {
        if (gone) {
            return null;
        }
        if (!rows.containsKey(id)) {
            tracked.stream().filter(mail -> id.equals(mail.getId())).findFirst().ifPresent(this::put);
        }
        return rows.get(id);
    }

    private static boolean flag(MailData row, String column) {
        return switch (column) {
            case "read_status" -> row.isRead();
            case "claimed_status" -> row.isClaimed();
            case "commands_executed" -> row.isCommandsExecuted();
            case "deleted_by_sender" -> row.isDeletedBySender();
            case "deleted_by_receiver" -> row.isDeletedByReceiver();
            default -> throw new IllegalArgumentException(column);
        };
    }

    private static MailData copy(MailData mail) {
        return GSON.fromJson(GSON.toJson(mail), MailData.class);
    }
}
