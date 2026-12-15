package me.kzheart.klib.ui;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MenuOpenCancelledTest {
    private final AtomicInteger severe = new AtomicInteger();
    private final Handler counter = new Handler() {
        @Override public void publish(LogRecord record) { if (record.getLevel().intValue() >= Level.SEVERE.intValue()) severe.incrementAndGet(); }
        @Override public void flush() { }
        @Override public void close() { }
    };
    private final Logger logger = Logger.getLogger("menu-test");

    @BeforeEach void watchErrors() { logger.addHandler(counter); }
    @AfterEach void stopWatching() { logger.removeHandler(counter); }

    @Test void cancelledOpenClosesTheSessionAndScopeWithoutAnError() throws Exception {
        try (MenuTestEnvironment f = new MenuTestEnvironment()) {
            f.rejectOpen = true;
            MenuHolder holder = f.menus.open(f.player, "forge", model("Forge"));
            assertTrue(holder.session().isClosed());
            assertTrue(holder.session().scope().isClosed());
            assertEquals(Optional.of(CloseReason.OPEN_CANCELLED), holder.session().closeReason());
            assertFalse(f.player.getOpenInventory().getTopInventory().getHolder() instanceof MenuHolder);
            assertEquals(0, severe.get());
            assertThrows(IllegalStateException.class, () -> holder.refresh(model("Forge")));
        }
    }

    @Test void cancelledReactiveOpenReturnsANonCurrentSessionAndSkipsOnOpen() throws Exception {
        try (MenuTestEnvironment f = new MenuTestEnvironment()) {
            AtomicInteger opened = new AtomicInteger();
            MenuPage<Integer> page = MenuPage.<Integer>builder("forge", ui -> model("Forge"))
                .onOpen(ui -> opened.incrementAndGet()).build();
            f.rejectOpen = true;
            ReactiveMenuSession<Integer> ui = f.menus.openReactive(f.player, page, 0, () -> { });
            assertFalse(ui.isCurrent());
            assertEquals(Optional.of(CloseReason.OPEN_CANCELLED), ui.closeReason());
            assertEquals(0, opened.get());
            assertEquals(0, severe.get());
            assertThrows(IllegalStateException.class, () -> ui.update(value -> value + 1));
            assertThrows(IllegalStateException.class, () -> ui.push(page, 1));
            f.rejectOpen = false;
            ReactiveMenuSession<Integer> retry = f.menus.openReactive(f.player, page, 0, () -> { });
            assertTrue(retry.isCurrent());
            assertEquals(Optional.empty(), retry.closeReason());
            assertEquals(1, opened.get());
        }
    }

    @Test void cancellingAReplacementLeavesNoStaleMenuWindow() throws Exception {
        try (MenuTestEnvironment f = new MenuTestEnvironment()) {
            ReactiveMenuSession<Integer> first = f.menus.openReactive(f.player, "first", 0, ui -> model("First"));
            assertTrue(first.isCurrent());
            f.rejectOpen = true;
            ReactiveMenuSession<Integer> second = f.menus.openReactive(f.player, "second", 0, ui -> model("Second"));
            assertFalse(first.isCurrent());
            assertTrue(first.closeReason().isPresent());
            assertEquals(Optional.of(CloseReason.OPEN_CANCELLED), second.closeReason());
            assertFalse(f.player.getOpenInventory().getTopInventory().getHolder() instanceof MenuHolder);
            assertEquals(0, severe.get());
        }
    }

    @Test void cancelledChildNavigationEndsQuietly() throws Exception {
        try (MenuTestEnvironment f = new MenuTestEnvironment()) {
            AtomicInteger childOpened = new AtomicInteger();
            MenuPage<Integer> parent = MenuPage.<Integer>builder("parent", ui -> model("Parent")).build();
            MenuPage<String> child = MenuPage.<String>builder("child", ui -> model("Child"))
                .onOpen(ui -> childOpened.incrementAndGet()).build();
            ReactiveMenuSession<Integer> ui = f.menus.openReactive(f.player, parent, 0, () -> { });
            assertTrue(ui.push(child, "detail"));
            f.rejectOpen = true;
            f.tick();
            assertEquals(0, childOpened.get());
            assertFalse(ui.isCurrent());
            assertEquals(0, severe.get());
        }
    }

    @Test void synchronousReplacementDuringOpenIsReportedAsReplaced() throws Exception {
        try (MenuTestEnvironment f = new MenuTestEnvironment()) {
            f.duringOpen = player -> f.current.put(player, f.inventory(null, 27));
            ReactiveMenuSession<Integer> ui = f.menus.openReactive(f.player, "forge", 0, s -> model("Forge"));
            assertFalse(ui.isCurrent());
            assertEquals(Optional.of(CloseReason.REPLACED), ui.closeReason());
            assertEquals(0, severe.get());
        }
    }

    @Test void viewFailuresAreStillRenderFailures() throws Exception {
        try (MenuTestEnvironment f = new MenuTestEnvironment()) {
            MenuPage<Integer> page = MenuPage.<Integer>builder("broken", ui -> model("Broken"))
                .onOpen(ui -> { throw new IllegalStateException("boom"); }).build();
            IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> f.menus.openReactive(f.player, page, 0, () -> { }));
            assertEquals("boom", failure.getMessage());
            assertTrue(severe.get() > 0);
        }
    }

    private static MenuModel model(String title) { return MenuCompiler.compile(MenuTemplate.builder(title, 1).build()); }
}
