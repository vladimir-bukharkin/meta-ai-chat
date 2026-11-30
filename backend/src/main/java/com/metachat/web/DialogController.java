package com.metachat.web;

import com.metachat.artifact.api.Artifacts;
import com.metachat.dialog.api.Dialogs;
import com.metachat.dialog.api.Messages;
import com.metachat.harnessx.api.ContentRouter;
import com.metachat.harnessx.api.WidgetView;
import com.metachat.identity.api.Users;
import com.metachat.shared.DialogId;
import com.metachat.shared.UserId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/api/dialogs")
@RequiredArgsConstructor
public class DialogController {

    private final Dialogs dialogs;
    private final Messages messages;
    private final Artifacts artifacts;
    private final ContentRouter contentRouter;
    private final Users users;

    public record CreateRequest(String title, String model) {}

    public record RenameRequest(@NotBlank String title) {}

    public record DialogDetail(Dialogs.DialogView dialog, List<Messages.MessageView> messages) {}

    @GetMapping
    public List<Dialogs.DialogView> list(Authentication auth) {
        return dialogs.list(userId(auth));
    }

    @PostMapping
    public Dialogs.DialogView create(Authentication auth, @Valid @RequestBody CreateRequest request) {
        return dialogs.create(userId(auth), request.title(), request.model());
    }

    @GetMapping("/{id}")
    public DialogDetail get(Authentication auth, @PathVariable String id) {
        DialogId dialogId = new DialogId(id);
        Dialogs.DialogView dialog = dialogs.get(userId(auth), dialogId);
        return new DialogDetail(dialog, messages.list(dialogId));
    }

    @PatchMapping("/{id}")
    public Dialogs.DialogView rename(Authentication auth, @PathVariable String id,
                                     @Valid @RequestBody RenameRequest request) {
        return dialogs.rename(userId(auth), new DialogId(id), request.title());
    }

    @DeleteMapping("/{id}")
    public void delete(Authentication auth, @PathVariable String id) {
        dialogs.delete(userId(auth), new DialogId(id));
    }

    @GetMapping("/{id}/artifacts")
    public List<Artifacts.ArtifactView> artifacts(Authentication auth, @PathVariable String id) {
        DialogId dialogId = new DialogId(id);
        dialogs.get(userId(auth), dialogId); // владение
        return artifacts.list(dialogId);
    }

    /** «Структурировать ответ» (§5.4, вариант C по требованию): типизация последнего ответа. */
    @PostMapping("/{id}/structure")
    public List<WidgetView> structure(Authentication auth, @PathVariable String id) {
        DialogId dialogId = new DialogId(id);
        dialogs.get(userId(auth), dialogId);
        List<Messages.MessageView> history = messages.list(dialogId);
        String lastAssistant = "";
        for (int i = history.size() - 1; i >= 0; i--) {
            if ("assistant".equals(history.get(i).role())) {
                lastAssistant = history.get(i).content();
                break;
            }
        }
        ContentRouter.Session session = contentRouter.newSession();
        List<WidgetView> widgets = new ArrayList<>(session.onText(lastAssistant));
        widgets.addAll(session.finish());
        return widgets;
    }

    private UserId userId(Authentication auth) {
        return new UserId(users.resolve(auth).id());
    }
}