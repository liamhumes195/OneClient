package org.polyfrost.oneclient.api;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

public interface BundleService {
    AtomicReference<BundleService> INSTANCE = new AtomicReference<>();

    static BundleService get() {
        return INSTANCE.get();
    }

    Snapshot snapshot();

    void addListener(Runnable listener);

    default void setBundleEnabled(String bundle, boolean enabled) {
        setBundleEnabled(bundle, enabled, List.of());
    }

    void setBundleEnabled(String bundle, boolean enabled, List<String> alsoDisable);

    void answerBundleOffer(String bundle, boolean take);

    default void setFileChoice(String bundle, String key, Choice choice) {
        setFileChoice(bundle, key, choice, List.of());
    }

    void setFileChoice(String bundle, String key, Choice choice, List<String> alsoDisable);

    CompletableFuture<Leaving> leaving(String bundle, String key, Choice choice);

    void answerOptionalOffers(List<FileRef> offered, List<FileRef> take);

    void setUpdateMode(UpdateMode mode);

    void applyUserUpdates(List<String> hashes);

    void declineUserUpdates(List<String> hashes);

    CompletableFuture<Void> checkNow();

    void markOnboarded();

    List<Notice> drainNotices();

    enum Choice { ENABLED, DISABLED, REMOVED }

    enum UpdateMode { PROMPT, AUTOMATIC, SKIP }

    record FileRef(String bundle, String key) {
    }

    record Dependent(String path, String name) {
    }

    record Leaving(int mods, List<Dependent> dependents) {
    }

    record Snapshot(
        List<BundleView> bundles,
        List<String> bundleOffers,
        List<FileView> optionalOffers,
        List<UserUpdate> userUpdates,
        UpdateMode updateMode,
        boolean busy,
        boolean restartNeeded,
        long lastCheck,
        boolean onboarded
    ) {
    }

    record BundleView(
        String name,
        String category,
        boolean enabled,
        boolean hidden,
        boolean enabledByDefault,
        List<FileView> files
    ) {
    }

    record FileView(
        String bundle,
        String key,
        String path,
        String name,
        String description,
        List<String> authors,
        String icon,
        boolean optional,
        boolean hidden,
        boolean advanced,
        Choice choice,
        boolean installed
    ) {
    }

    record UserUpdate(
        String hash,
        String path,
        String provider,
        String projectId,
        String name,
        String fromVersion,
        String toVersion,
        String toVersionId
    ) {
    }

    record Notice(Kind kind, String message, List<String> files) {
        public enum Kind { UPDATED, INSTALLED, REMOVED, KEPT_CONFIG_EDITS, FAILED, RESTART_NEEDED }
    }
}
