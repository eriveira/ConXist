package com.conxist.workspaces.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import com.conxist.platform.CurrentPerson;
import com.conxist.platform.NotFound;
import com.conxist.platform.RuleViolation;
import com.conxist.sources.Provider;
import com.conxist.sources.SourceAdded;
import com.conxist.testing.ImmediateUnitOfWork;
import com.conxist.testing.TestClock;
import com.conxist.workspaces.domain.Workspace;
import org.junit.jupiter.api.Test;

class WorkspacesTest {

    private static final UUID ALEX = UUID.randomUUID();
    private static final UUID DANA = UUID.randomUUID();

    private final InMemoryWorkspaces repository = new InMemoryWorkspaces();
    private UUID signedIn = ALEX;
    private final CurrentPerson person = () -> signedIn;
    private final CreateWorkspace create =
            new CreateWorkspace(repository, new ImmediateUnitOfWork(), TestClock.fixed(), person);
    private final ListWorkspaces list = new ListWorkspaces(repository, person);
    private final ClaimUnownedWorkspaces claim = new ClaimUnownedWorkspaces(repository, TestClock.fixed());
    private final CountSources count = new CountSources(repository);
    private final UpdateWorkspace update = new UpdateWorkspace(repository, new ImmediateUnitOfWork(), person);
    private final List<String> purged = new ArrayList<>();
    private final DeleteWorkspace delete = new DeleteWorkspace(repository,
            List.of(module("agents", 40), module("capture", 20), module("sources", 30)), new ImmediateUnitOfWork(),
            person);

    @Test
    void a_created_workspace_is_listed_with_no_sources() {
        WorkspaceView created = create.create("Acme Product", "Specs");

        assertThat(created.sourceCount()).isZero();
        assertThat(created.createdAt()).isEqualTo(TestClock.NOW);
        assertThat(list.list()).extracting(WorkspaceView::name).containsExactly("Acme Product");
        assertThat(list.exists(created.id())).isTrue();
        assertThat(list.exists(UUID.randomUUID())).isFalse();
        assertThat(list.ids()).containsExactly(created.id());
    }

    @Test
    void names_are_unique_ignoring_case() {
        create.create("Acme", "");

        assertThatThrownBy(() -> create.create(" ACME ", ""))
                .isInstanceOf(RuleViolation.class)
                .hasMessage("A workspace named \"ACME\" already exists.")
                .extracting(e -> ((RuleViolation) e).code()).isEqualTo("workspace.name-taken");
    }

    @Test
    void a_workspace_takes_a_new_name_and_description_and_keeps_its_sources() {
        WorkspaceView workspace = create.create("Acme", "");
        count.sourceAdded(new SourceAdded(UUID.randomUUID(), workspace.id(), Provider.UPLOAD, "Specs", TestClock.NOW));

        WorkspaceView updated = update.update(workspace.id(), " Acme Product ", "Checkout and payments");

        assertThat(updated.name()).isEqualTo("Acme Product");
        assertThat(updated.description()).isEqualTo("Checkout and payments");
        assertThat(updated.sourceCount()).isEqualTo(1);
        assertThat(updated.createdAt()).isEqualTo(workspace.createdAt());
        assertThat(list.list()).singleElement().extracting(WorkspaceView::name).isEqualTo("Acme Product");
    }

    @Test
    void a_workspace_may_keep_its_own_name_in_other_case_but_not_take_another_ones() {
        WorkspaceView acme = create.create("Acme", "");
        create.create("Globex", "");

        assertThat(update.update(acme.id(), "ACME", "").name()).isEqualTo("ACME");
        assertThatThrownBy(() -> update.update(acme.id(), "globex", ""))
                .isInstanceOf(RuleViolation.class)
                .extracting(e -> ((RuleViolation) e).code()).isEqualTo("workspace.name-taken");
    }

    @Test
    void an_update_follows_the_same_rules_and_needs_the_workspace_to_exist() {
        WorkspaceView acme = create.create("Acme", "");

        assertThatThrownBy(() -> update.update(acme.id(), " ", ""))
                .extracting(e -> ((RuleViolation) e).code()).isEqualTo("workspace.name-required");
        assertThatThrownBy(() -> update.update(UUID.randomUUID(), "Other", ""))
                .isInstanceOf(NotFound.class)
                .extracting(e -> ((NotFound) e).code()).isEqualTo("workspace.not-found");
    }

    @Test
    void counts_each_source_once_even_when_the_event_comes_twice() {
        WorkspaceView workspace = create.create("Acme", "");
        SourceAdded added = new SourceAdded(UUID.randomUUID(), workspace.id(), Provider.UPLOAD, "Specs", TestClock.NOW);

        count.sourceAdded(added);
        count.sourceAdded(added);

        assertThat(list.list()).singleElement().extracting(WorkspaceView::sourceCount).isEqualTo(1);
    }

    @Test
    void a_workspace_is_deleted_with_every_modules_data_once_its_name_is_typed() {
        WorkspaceView acme = create.create("Acme Product", "");
        WorkspaceView globex = create.create("Globex", "");

        delete.delete(acme.id(), " Acme Product ");

        assertThat(purged).containsExactly("capture " + acme.id(), "sources " + acme.id(), "agents " + acme.id(),
                "capture files", "sources files", "agents files");
        assertThat(list.list()).extracting(WorkspaceView::id).containsExactly(globex.id());
    }

    @Test
    void a_delete_needs_the_exact_name_and_keeps_the_last_workspace() {
        WorkspaceView acme = create.create("Acme Product", "");

        assertCode(() -> delete.delete(acme.id(), "acme product"), "workspace.name-mismatch");
        assertCode(() -> delete.delete(acme.id(), null), "workspace.name-mismatch");
        assertCode(() -> delete.delete(acme.id(), "Acme Product"), "workspace.last");
        assertThatThrownBy(() -> delete.delete(UUID.randomUUID(), "Acme Product")).isInstanceOf(NotFound.class);
        assertThat(purged).isEmpty();
        assertThat(list.exists(acme.id())).isTrue();
    }

    @Test
    void a_person_sees_and_changes_only_the_workspaces_they_belong_to() {
        WorkspaceView alexs = create.create("Acme", "");
        signedIn = DANA;
        WorkspaceView danas = create.create("Globex", "");

        assertThat(list.list()).extracting(WorkspaceView::id).containsExactly(danas.id());
        assertThat(list.isMember(danas.id(), DANA)).isTrue();
        assertThat(list.isMember(alexs.id(), DANA)).isFalse();
        assertThatThrownBy(() -> update.update(alexs.id(), "Mine", "")).isInstanceOf(NotFound.class);
        assertThatThrownBy(() -> delete.delete(alexs.id(), "Acme")).isInstanceOf(NotFound.class);
        assertCode(() -> delete.delete(danas.id(), "Globex"), "workspace.last");
    }

    @Test
    void the_workspaces_nobody_owns_go_to_the_person_given_them() {
        repository.saveIfNameFree(Workspace.create(UUID.randomUUID(), "Before sign-in", "", TestClock.NOW));
        signedIn = DANA;
        WorkspaceView danas = create.create("Globex", "");
        signedIn = ALEX;

        assertThat(claim.giveTo(ALEX)).isEqualTo(1);

        assertThat(list.list()).extracting(WorkspaceView::name).containsExactly("Before sign-in");
        assertThat(list.isMember(danas.id(), ALEX)).isFalse();
    }

    private com.conxist.platform.WorkspaceData module(String name, int order) {
        return new com.conxist.platform.WorkspaceData() {
            @Override
            public int order() {
                return order;
            }

            @Override
            public void deleteAll(UUID workspaceId) {
                purged.add(name + " " + workspaceId);
            }

            @Override
            public void afterDeleted(UUID workspaceId) {
                purged.add(name + " files");
            }
        };
    }

    private static void assertCode(Runnable action, String code) {
        assertThatThrownBy(action::run).isInstanceOf(RuleViolation.class)
                .extracting(e -> ((RuleViolation) e).code()).isEqualTo(code);
    }

    private static final class InMemoryWorkspaces implements WorkspaceRepository {

        private final List<Workspace> workspaces = new ArrayList<>();
        private final Set<List<UUID>> sources = new HashSet<>();
        private final Set<List<UUID>> members = new HashSet<>();

        @Override
        public List<WorkspaceView> findAllFor(UUID personId) {
            return findAll().stream().filter(w -> isMember(w.id(), personId)).toList();
        }

        @Override
        public List<UUID> idsFor(UUID personId) {
            return findAllFor(personId).stream().map(WorkspaceView::id).toList();
        }

        @Override
        public boolean isMember(UUID workspaceId, UUID personId) {
            return members.contains(List.of(workspaceId, personId));
        }

        @Override
        public void addOwner(UUID workspaceId, UUID personId, Instant at) {
            members.add(List.of(workspaceId, personId));
        }

        @Override
        public int giveUnownedTo(UUID personId, Instant at) {
            int given = 0;
            for (Workspace workspace : workspaces) {
                if (members.stream().noneMatch(pair -> pair.get(0).equals(workspace.id()))) {
                    members.add(List.of(workspace.id(), personId));
                    given++;
                }
            }
            return given;
        }

        @Override
        public boolean saveIfNameFree(Workspace workspace) {
            return !nameTaken(workspace.name()) && workspaces.add(workspace);
        }

        @Override
        public Optional<WorkspaceView> find(UUID workspaceId) {
            return findAll().stream().filter(w -> w.id().equals(workspaceId)).findFirst();
        }

        @Override
        public boolean updateIfNameFree(Workspace workspace) {
            if (workspaces.stream().anyMatch(w -> !w.id().equals(workspace.id())
                    && w.name().equalsIgnoreCase(workspace.name()))) {
                return false;
            }
            workspaces.replaceAll(w -> w.id().equals(workspace.id()) ? workspace : w);
            return true;
        }

        @Override
        public List<UUID> ids() {
            return workspaces.stream().map(Workspace::id).toList();
        }

        @Override
        public List<WorkspaceView> findAll() {
            return workspaces.stream().map(w -> new WorkspaceView(w.id(), w.name(), w.description(),
                    (int) sources.stream().filter(pair -> pair.get(0).equals(w.id())).count(), w.createdAt()))
                    .toList();
        }

        @Override
        public boolean exists(UUID workspaceId) {
            return workspaces.stream().anyMatch(w -> w.id().equals(workspaceId));
        }

        @Override
        public boolean nameTaken(String name) {
            return workspaces.stream().anyMatch(w -> w.name().equalsIgnoreCase(name));
        }

        @Override
        public void delete(UUID workspaceId) {
            workspaces.removeIf(w -> w.id().equals(workspaceId));
        }

        @Override
        public void recordSource(UUID workspaceId, UUID sourceId) {
            sources.add(List.of(workspaceId, sourceId));
        }
    }
}
