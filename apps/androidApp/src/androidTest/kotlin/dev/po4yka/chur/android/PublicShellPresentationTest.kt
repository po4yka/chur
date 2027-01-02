package dev.po4yka.chur.android

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.po4yka.chur.app.PublicShell
import dev.po4yka.chur.app.publicshell.PublicUtilityStore
import dev.po4yka.chur.app.publicshell.LocalPublicUtilities
import dev.po4yka.chur.app.notes.NoteEditorScreen
import dev.po4yka.chur.app.notes.OpenNote
import dev.po4yka.chur.app.notes.NotesScreen
import dev.po4yka.chur.app.notes.Disclosure
import dev.po4yka.chur.app.notes.PublicSettingsScreen
import dev.po4yka.chur.app.publicshell.CalculatorScreen
import dev.po4yka.chur.app.publicshell.CameraScreen
import dev.po4yka.chur.app.publicshell.PublicCameraPhoto
import dev.po4yka.chur.app.theme.ChurTheme
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PublicShellPresentationTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    @Test
    fun pet_native_drag_long_press_and_renderer_lifecycle() {
        val shown = mutableStateOf(true)
        present(scale = 1f, nativeSurface = true, content = { if (shown.value) dev.po4yka.chur.app.publicshell.PetScreen({}, { false }) }) { f ->
            f.assertPetVisible()
            val before = f.bounds("Chur companion")
            f.gesture("Chur companion", 100f, -100f, 250)
            assertTrue(f.await { f.bounds("Chur companion").left > before.left + 50f })
            f.gesture("Sleep", 0f, 0f, 800)
            assertTrue(f.await { f.has("Minutes") })
            f.confirm("Cancel")
            assertTrue(f.has("Chur companion"))
            val frames = java.util.concurrent.atomic.AtomicInteger()
            f.observeTextureFrames(frames)
            assertTrue(f.await { frames.get() > 2 })
            val start = frames.get()
            SystemClock.sleep(1100)
            val foregroundFrames = frames.get() - start
            assertTrue("30 fps cap: $foregroundFrames frames in 1.1 seconds", foregroundFrames in 1..34)
            f.assertPetEyesVisible()
            val memory = mutableListOf(android.os.Debug.getPss())
            repeat(6) {
                f.main { shown.value = false }
                assertTrue(f.await { f.textureCount() == 0 })
                f.main { shown.value = true }
                assertTrue(f.await { f.textureCount() == 1 })
                val beforeFrames = frames.get()
                f.observeTextureFrames(frames)
                assertTrue(f.await { frames.get() > beforeFrames + 2 })
                f.assertPetVisible()
                memory += android.os.Debug.getPss()
            }
            f.main { f.activity.moveTaskToBack(true) }
            SystemClock.sleep(400)
            val backgroundStart = frames.get()
            SystemClock.sleep(1100)
            assertEquals("No native frames in the background", backgroundStart, frames.get())
            File(requireNotNull(f.activity.getExternalFilesDir(null)), "pet-runtime.txt").writeText(
                "foreground_frames_1100ms=$foregroundFrames\nbackground_frames_1100ms=${frames.get() - backgroundStart}\npss_kib_after_open=$memory\n")
            f.main { shown.value = false }
            assertTrue(f.await { f.textureCount() == 0 })
        }
    }

    @Test
    fun an_idle_firefly_can_be_accepted_by_button_or_drag() {
        present(scale = 1f, content = { dev.po4yka.chur.app.publicshell.PetScreen({}, { false }) }) { f ->
            assertTrue(f.await { f.has("Firefly") && f.has("Play") })
            f.click("Play")
            assertTrue(f.await { f.has("Put toy away") && !f.has("Firefly") })
            f.click("Put toy away")
            assertTrue(f.await { f.has("Firefly") })
            SystemClock.sleep(1_000)
            f.gesture("Firefly", 40f, 70f, 300)
            assertTrue(f.await { f.has("Put toy away") && !f.has("Firefly") })
            f.click("Sleep")
            assertTrue(f.await { f.has("Chur is sleeping") })
            assertFalse(f.has("Play"))
        }
    }

    @Test
    fun pet_follows_the_toy_while_the_pointer_moves_each_frame() {
        present(scale = 1f, content = { dev.po4yka.chur.app.publicshell.PetScreen({}, { false }) }) { f ->
            assertTrue(f.await { f.has("Chur companion") })
            val start = f.bounds("Chur companion")
            f.click("Toy")
            val finished = CountDownLatch(1)
            f.main {
                val origin = IntArray(2).also(f.view::getLocationInWindow)
                val started = SystemClock.uptimeMillis()
                val y = start.center.y - origin[1] - start.height / 2
                val framesToDrag = 40
                f.view.postOnAnimation(object : Runnable {
                    var frame = 0
                    override fun run() {
                        val x = start.center.x - origin[0] + frame % 2 * 4
                        val action = when (frame) {
                            0 -> android.view.MotionEvent.ACTION_DOWN
                            framesToDrag -> android.view.MotionEvent.ACTION_UP
                            else -> android.view.MotionEvent.ACTION_MOVE
                        }
                        val event = android.view.MotionEvent.obtain(started, SystemClock.uptimeMillis(), action, x, y, 0)
                        try { f.view.dispatchTouchEvent(event) } finally { event.recycle() }
                        if (frame++ < framesToDrag) f.view.postOnAnimation(this) else finished.countDown()
                    }
                })
            }
            assertTrue(finished.await(10, TimeUnit.SECONDS))
            assertTrue("Chur must move during the drag", f.bounds("Chur companion").center.y < start.center.y - start.height / 4)
        }
    }

    @Test
    fun pet_follows_the_toy_into_space_added_by_a_resize() {
        present(height = 380, scale = 1f, content = { dev.po4yka.chur.app.publicshell.PetScreen({}, { false }) }) { f ->
            f.click("Toy")
            f.gesture("Chur companion", 0f, 0f, 100)
            val oldBottom = f.bounds("Put toy away").top
            f.main {
                f.view.layoutParams = f.view.layoutParams.apply {
                    height = (640 * f.view.resources.displayMetrics.density).toInt()
                }
            }
            val petHeight = f.bounds("Chur companion").height
            assertTrue(f.await { f.bounds("Put toy away").top > oldBottom + petHeight })
            val targetY = f.bounds("Put toy away").top - petHeight / 2
            f.gesture("Chur companion", 0f, targetY - f.bounds("Chur companion").center.y, 200)
            assertTrue(f.await { f.bounds("Chur companion").center.y > oldBottom })
        }
    }

    @Test
    fun star_game_changes_scenery_and_returns_to_care_without_writing_progress() {
        val files = mutableMapOf<String, String>()
        val store = PublicUtilityStore({ files[it] }, { key, value -> files[key] = value })
        present(width = 390, height = 844, scale = 1f, nativeSurface = true, content = {
            CompositionLocalProvider(LocalPublicUtilities provides store) {
                dev.po4yka.chur.app.publicshell.PetScreen({}, { false }, showFirstWriteDisclosure = true)
            }
        }) { f ->
            assertTrue(f.await { f.has("Chur companion") })
            f.assertPetVisible()
            f.click("★  Catch stars")
            for (star in 1..5) {
                assertTrue(f.await { f.has("Catch star $star") })
                if (star == 1) f.capture("pet-forest.png")
                f.click("Catch star $star")
            }
            assertTrue(f.await { f.has("★  Catch stars") })
            for (scene in listOf("Sunset bay", "Northern lights", "Home")) {
                f.click("Change scene")
                assertEquals(scene, f.state("Change scene"))
                f.capture("pet-${scene.replace(' ', '-')}.png")
            }
            f.click("Treat")
            assertTrue(files.isEmpty())
        }
    }

    @Test
    fun pet_sleep_treat_and_toy_remain_accessible_without_progression() {
        present(scale = 1f, nativeSurface = true, content = { dev.po4yka.chur.app.publicshell.PetScreen({}, { false }) }) { f ->
            assertTrue(f.await { f.has("Chur companion") })
            f.assertPetVisible()
            val center = f.bounds("Chur companion").center
            f.click("Treat")
            f.click("Toy")
            assertTrue(f.await { f.has("Put toy away") })
            f.click("Put toy away")
            f.click("Sleep")
            assertTrue(f.await { f.has("Chur is sleeping") })
            assertTrue("Chur rests in the lower corner", f.await {
                val resting = f.bounds("Chur is sleeping").center
                resting.x < center.x && resting.y > center.y
            })
            f.click("Wake")
            assertTrue(f.await { f.has("Chur companion") })
            f.capture("pet-awake.png")
        }
    }

    @Test
    fun pet_sleep_survives_scene_reopen_only_after_storage_is_acknowledged() {
        val files = mutableMapOf<String, String>()
        val shown = mutableStateOf(true)
        val disclosureDue = mutableStateOf(true)
        present(scale = 1f, content = {
            if (shown.value) {
                val store = androidx.compose.runtime.remember { dev.po4yka.chur.app.publicshell.PublicUtilityStore(files::get, files::put) }
                CompositionLocalProvider(dev.po4yka.chur.app.publicshell.LocalPublicUtilities provides store) {
                    dev.po4yka.chur.app.publicshell.PetScreen({}, { false },
                        showFirstWriteDisclosure = disclosureDue.value, onAcknowledgeDisclosure = { disclosureDue.value = false })
                }
            }
        }) { f ->
            f.click("Sleep")
            f.confirm("Cancel")
            assertTrue(f.await { f.has("Chur companion") })
            assertTrue(files.isEmpty())
            f.click("Sleep")
            f.confirm("Got it")
            assertTrue(f.await { f.has("Chur is sleeping") })
            f.main { shown.value = false }
            assertTrue(f.await { !f.has("Wake") })
            f.main { shown.value = true }
            assertTrue(f.await { f.has("Chur is sleeping") })
            f.click("Wake")
            f.main { shown.value = false }
            assertTrue(f.await { !f.has("Sleep") })
            f.main { shown.value = true }
            assertTrue(f.await { f.has("Chur companion") })
        }
    }

    @Test
    fun pet_long_press_does_not_sleep_and_background_revokes_code_input() {
        val epoch = mutableStateOf(0L)
        present(scale = 1f, nativeSurface = true, content = { dev.po4yka.chur.app.publicshell.PetScreen({}, { false }, epoch.value) }) { f ->
            f.hold("Sleep")
            assertTrue(f.await { f.has("Minutes") })
            assertFalse(f.has("Access code"))
            f.enterNoteText("12345678")
            f.confirm("Start")
            assertTrue(f.await { f.has("Minutes") })
            f.enterNoteText("1")
            f.confirm("Start")
            assertTrue(f.await { f.has("Chur is sleeping") })
            f.click("Wake")
            assertTrue(f.await { f.has("Chur companion") })
            f.hold("Sleep")
            assertTrue(f.await { f.has("Minutes") })
            f.main { epoch.value++ }
            assertTrue(f.await { !f.has("Minutes") })
        }
    }

    @Test
    fun accessible_move_changes_the_pet_position_in_a_one_pet_wide_scene() {
        present(width = 144, scale = 1f, content = { dev.po4yka.chur.app.publicshell.PetScreen({}, { false }) }) { f ->
            assertTrue(f.await { f.has("Chur companion") })
            val before = f.bounds("Chur companion")
            assertTrue(f.customAction("Chur companion", "Move Chur"))
            assertTrue(f.await { f.bounds("Chur companion").top != before.top })
            val firstEdge = f.bounds("Chur companion")
            assertEquals(before.left, firstEdge.left, 0f)
            assertTrue(f.customAction("Chur companion", "Move Chur"))
            assertTrue(f.await { f.bounds("Chur companion").top != firstEdge.top })
            val travel = kotlin.math.abs(f.bounds("Chur companion").top - firstEdge.top).toInt()
            val controlsTop = f.bounds("Treat").top
            f.main { f.view.layoutParams = f.view.layoutParams.apply { height -= travel } }
            assertTrue(f.await { f.bounds("Treat").top < controlsTop })
            assertFalse(f.customAction("Chur companion", "Move Chur"))
        }
    }

    @Test
    fun chur_approaches_a_still_hand_and_the_accessible_offer() {
        present(width = 360, scale = 1f, nativeSurface = true, content = { dev.po4yka.chur.app.publicshell.PetScreen({}, { false }) }) { f ->
            assertTrue(f.await { f.has("Chur companion") })
            assertTrue(f.await { f.textureCount() == 1 })
            val rendered = java.util.concurrent.atomic.AtomicInteger()
            f.observeTextureFrames(rendered)
            assertTrue("The pet must render before the first tap", f.await { rendered.get() > 2 })
            f.assertPetVisible()
            val before = f.bounds("Chur companion")
            val height = before.height
            f.gesture("Chur companion", 0f, 0f, 80, startOffsetY = height * .6f)
            val responded = f.await { f.state("Chur companion") == "Responding to your call" }
            assertTrue("No response at $before, now ${f.bounds("Chur companion")}, ${rendered.get()} frames", responded)
            assertEquals(before.top, f.bounds("Chur companion").top, 1f)
            f.gesture("Chur companion", 0f, 0f, 80, startOffsetY = height * 1.3f)
            val sceneBottom = f.bounds("Treat").top - 8 * f.view.resources.displayMetrics.density
            assertTrue("The pet must stop at the edge of the playable area", f.await {
                kotlin.math.abs(f.bounds("Chur companion").bottom - sceneBottom) <= 1f
            })
            f.gesture("Chur companion", 0f, 0f, 1500, startOffsetY = -height * .8f)
            assertTrue(f.await { f.bounds("Chur companion").top < before.top + height * .4f })
            val approached = f.bounds("Chur companion")
            f.click("Offer hand")
            assertTrue(f.await { kotlin.math.abs(f.bounds("Chur companion").left - approached.left) > before.width * .2f })
        }
    }

    @Test
    fun idle_pet_explores_after_resting_where_it_was_placed() {
        present(scale = 1f, content = { dev.po4yka.chur.app.publicshell.PetScreen({}, { false }) }) { f ->
            assertTrue(f.await { f.has("Chur companion") })
            f.gesture("Chur companion", 60f, -55f, 250)
            val placed = f.bounds("Chur companion")
            SystemClock.sleep(5_000)
            assertEquals(placed, f.bounds("Chur companion"))
            assertTrue("Chur must explore on its own", f.await(timeoutMs = 40_000) {
                (f.bounds("Chur companion").center - placed.center).getDistance() > placed.height * .2f
            })
        }
    }

    @Test
    fun reduced_motion_answers_in_place_and_keeps_play_available() {
        present(scale = 1f, nativeSurface = true, content = {
            CompositionLocalProvider(dev.po4yka.chur.app.theme.LocalChurMotion provides dev.po4yka.chur.app.theme.ChurMotion(true)) {
                dev.po4yka.chur.app.publicshell.PetScreen({}, { false })
            }
        }) { f ->
            assertTrue(f.await { f.has("Chur companion") })
            val before = f.bounds("Chur companion")
            assertTrue(f.customAction("Chur companion", "Call Chur"))
            assertTrue(f.await { f.state("Chur companion") == "Responding to your call" })
            assertEquals(before, f.bounds("Chur companion"))
            f.click("Toy")
            assertTrue(f.await { f.has("Put toy away") })
            f.gesture("Chur companion", 80f, -100f, 400)
            assertEquals(before, f.bounds("Chur companion"))
        }
    }

    @Test
    fun pet_large_text_keeps_settings_and_actions_available() {
        for (dark in listOf(false, true)) {
            present(dark = dark, nativeSurface = true, content = { dev.po4yka.chur.app.publicshell.PetScreen({}, { false }) }) { f ->
                assertTrue(f.await { f.has("Chur companion") })
                val target = 48 * f.view.resources.displayMetrics.density - 1
                for (label in listOf("Treat", "Toy", "Sleep", "Offer hand", "Settings")) {
                    val bounds = f.bounds(label)
                    assertTrue("$label must have a 48dp target: $bounds", bounds.width >= target && bounds.height >= target)
                }
                f.assertSolidPetBackground()
                f.click("Treat")
                f.click("Settings")
                f.capture("pet-large-text-$dark.png")
            }
        }
    }

    @Test
    fun notes_grid_sorts_within_pinned_groups_and_checklist_preserves_markdown() {
        val notes = listOf(
            dev.po4yka.chur.notes.Note("a", "Saturday", "- [x] Museum\n- [ ] Bookshop", 1, pinned = true),
            dev.po4yka.chur.notes.Note("b", "Zinnia", "Water twice a week", 3, folder = "Garden"),
            dev.po4yka.chur.notes.Note("c", "Aster", "Plant in the spring", 2, tags = listOf("flowers")),
        )
        present(width = 390, height = 844, scale = 1f, content = {
            NotesScreen(notes, "", {}, onOpen = {}, onCreate = {}, onOpenSettings = {})
        }) { f ->
            assertTrue(f.await { f.has("Aster") })
            f.click("Grid view")
            f.click("Sort notes")
            f.click("Title")
            assertTrue(f.await { f.bounds("Aster").left < f.bounds("Zinnia").left })
            assertTrue(f.bounds("Saturday").top < f.bounds("Aster").top)
            f.capture("notes-grid.png")
            f.click("List view")
            assertTrue(f.await { f.bounds("Aster").top < f.bounds("Zinnia").top })
            f.click("Folders and tags")
            f.click("Filter by tag flowers")
            assertTrue(f.await { f.has("Aster") && !f.has("Zinnia") })
        }
        val saved = mutableStateOf(notes.first())
        present(width = 390, height = 844, scale = 1f, content = {
            NoteEditorScreen(OpenNote(notes.first(), false), onSave = { saved.value = it },
                onRemove = {}, onBack = {}, onOpenSettings = {}, savedNote = saved.value)
        }) { f ->
            assertTrue(f.await { f.has("Complete item 2") })
            f.click("Complete item 2")
            assertTrue(f.await { saved.value.body == "- [x] Museum\n- [x] Bookshop" })
            f.capture("notes-checklist.png")
            f.click("Remove item 1")
            assertTrue(f.await { saved.value.body == "- [x] Bookshop" })
            f.click("Undo")
            assertTrue(f.await { saved.value.body == "- [x] Museum\n- [x] Bookshop" })
        }
    }

    @Test
    fun selecting_all_notes_only_applies_the_bulk_action_to_search_results() {
        val orchid = dev.po4yka.chur.notes.Note("a", "Orchid", "", 1)
        val pine = dev.po4yka.chur.notes.Note("b", "Pine", "", 2)
        var affected = emptyList<String>()
        present(scale = 1f, content = {
            NotesScreen(notes = listOf(orchid, pine), query = "Orchid", onQueryChange = {},
                onBulkAction = { notes, _ -> affected = notes.map { it.id } },
                onOpen = {}, onCreate = {}, onOpenSettings = {})
        }) { f ->
            assertTrue(f.await { f.has("Orchid") })
            assertFalse(f.has("Pine"))
            f.hold("Orchid")
            f.click("Select all")
            f.click("Pin")
            assertEquals(listOf("a"), affected)
        }
    }

    @Test
    fun empty_note_is_a_draft_until_edited_and_saved() {
        val note = dev.po4yka.chur.notes.Note("draft", "", "", 1)
        val saved = mutableStateOf<dev.po4yka.chur.notes.Note?>(null)
        var pending: dev.po4yka.chur.notes.Note? = null
        val due = mutableStateOf(true)
        present(scale = 1f, content = {
            NoteEditorScreen(OpenNote(note, isNew = true), onSave = { pending = it }, onRemove = {}, onBack = {},
                onOpenSettings = {}, savedNote = saved.value, showFirstWriteDisclosure = due.value,
                onAcknowledgeDisclosure = { due.value = false })
        }) { f ->
            assertTrue(f.await { f.has("Data storage") })
            assertFalse(f.has("Title"))
            assertTrue(pending == null)
            f.click("Got it")
            assertTrue(f.await { f.has("Draft") })
            assertFalse(f.has("Saving…"))
            f.enterNoteText("New text")
            assertTrue(f.await { f.has("Saving…") })
            assertTrue(f.await { pending?.let { it.title == "New text" || it.body == "New text" } == true })
            f.main { saved.value = pending }
            assertTrue(f.await { f.has("Saved") })
        }
    }

    @Test
    fun russian_note_actions_and_trash_confirmation_follow_the_selected_language() {
        val note = dev.po4yka.chur.notes.Note("a", "Текст", "", 1)
        present(language = "ru", scale = 2f, content = {
            NoteEditorScreen(OpenNote(note, isNew = false), onSave = {}, onRemove = {}, onBack = {},
                onOpenSettings = {}, savedNote = note)
        }) { f ->
            assertTrue(f.await { f.has("Ещё") })
            f.click("Изображения и файлы")
            assertTrue(f.await { f.has("Добавить изображение или файл") })
            assertFalse(f.has("Корзина"))
            assertFalse(f.has("Экспортировать пакет заметки"))
            f.confirm("Ещё")
            assertTrue(f.await { f.has("Экспортировать пакет заметки") })
            assertFalse(f.has("Добавить изображение или файл"))
            f.click("Корзина")
            assertTrue(f.await { f.has("Переместить заметку в корзину?") })
            f.assertDialogUsesAvailableWidth("Переместить заметку в корзину?")
            assertTrue(f.has("Переместить в корзину"))
            f.confirm("Отмена")
            assertTrue(f.await { !f.has("Переместить заметку в корзину?") })
        }
    }

    @Test
    fun notes_keep_search_and_settings_without_brand_controls() {
        val query = mutableStateOf("")
        var trashRefreshes = 0
        present(content = { NotesScreen(notes = emptyList(), query = query.value, onQueryChange = { query.value = it }, onOpen = {}, onCreate = {}, onOpenSettings = {}, onRefreshTrash = { trashRefreshes++ }) }) { f ->
            assertTrue(f.await { f.has("Search notes") })
            assertFalse(f.has("Show Chur"))
            assertFalse(f.has("Chur companion. Drag to move, activate to greet."))
            assertFalse(f.has("Trash"))
            f.click("More")
            f.capture("public-notes-320-font2.png")
            f.click("Trash")
            assertTrue(f.await { f.has("Trash is empty or no notes match these filters.") })
            assertEquals(1, trashRefreshes)
            f.click("Back")
            assertTrue(f.await { f.has("Notes") && !f.has("Trash") })
            f.assertLabelFits("Notes")
        }
    }

    @Test
    fun narrow_double_font_calculator_keeps_keys_history_and_settings_reachable() {
        var settings = 0
        present(content = { CalculatorScreen(onOpenSettings = { settings++ }) }) { f ->
            for (key in listOf("2", "Add", "3", "Equals")) f.click(key)
            assertTrue(f.await { f.has("Calculator result: 5") })
            f.reveal("Calculator result: 5")
            f.capture("public-calculator-result-320-font2.png")
            f.click("Settings")
            assertEquals(1, settings)
            f.assertLabelFits("Calculator")
            f.reveal("Equals")
            f.assertLabelFits("=")
            f.capture("public-calculator-keys-320-font2.png")
            f.click("History")
            assertTrue(f.await { f.has("Use") })
            f.click("Use")
            assertTrue(f.await { f.has("Calculator result: 5") })
        }
    }

    @Test
    fun compact_calculator_shows_the_result_and_the_last_row_without_scrolling() {
        present(width = 320, height = 640, scale = 1f, content = { CalculatorScreen(onOpenSettings = {}) }) { f ->
            for (mode in listOf("basic", "scientific")) {
                if (mode == "scientific") f.click("Scientific")
                assertTrue(f.await { f.has("Equals") })
                f.assertLabelFits("0", 1f)
                f.assertLabelFits("0", 1f, last = true)
                f.assertLabelFits("=", 1f)
                f.assertLabelFits("AC", 1f)
                assertTrue(f.bounds("Equals").height >= 48 * f.activity.resources.displayMetrics.density - 1)
                f.capture("calculator-$mode-320.png")
            }
            f.click("ƒx")
            f.click("sqrt(")
            assertTrue(f.await { f.has("Expression") })
        }
    }

    @Test
    fun memory_recall_works_as_an_operand_and_conversions_do_not_auto_submit() {
        var submissions = 0
        present(width = 390, height = 844, scale = 1f, content = {
            CalculatorScreen(onOpenSettings = {}, onSubmitCode = { submissions++; false })
        }) { f ->
            for (key in listOf("9", "M+", "Clear all", "4", "M−", "Clear all", "2", "Add", "MR", "Equals")) f.click(key)
            assertTrue(f.has("Calculator result: 7"))
            f.assertLabelFits("MR", 1f)
            f.assertLabelFits("M+", 1f)
            f.assertVerticallySeparated("M+", "Percent")
            f.capture("calculator-memory.png")
            f.click("Clear all")
            f.click("1")
            f.click("Convert")
            f.click("Swap")
            assertTrue(f.await { f.has("1.609344 km") })
            f.click("Use result")
            assertTrue(f.await { f.has("Calculator result: 1.609344") })
            assertEquals(1, submissions)
        }
    }

    @Test
    fun scientific_clear_resets_the_expression_display_and_copied_result() {
        present(scale = 1f, content = { CalculatorScreen(onOpenSettings = {}) }) { f ->
            for (key in listOf("Scientific", "2", "Add", "3", "Equals")) f.click(key)
            assertTrue(f.has("Calculator result: 5"))
            for (key in listOf("Divide", "0", "Equals")) f.click(key)
            assertTrue(f.has("Cannot divide by zero"))
            assertFalse(f.has("Calculator result: 5"))
            f.click("Clear all")
            assertTrue(f.has("Calculator result: 0"))
            f.click("Copy")
            f.main {
                val clipboard = f.activity.getSystemService(android.content.ClipboardManager::class.java)
                assertEquals("0", clipboard.primaryClip?.getItemAt(0)?.text?.toString())
            }
            f.click("7")
            f.click("Equals")
            assertTrue(f.has("Calculator result: 7"))
        }
    }

    @Test
    fun calculator_keeps_history_after_a_failed_initial_read() {
        val files = mutableMapOf<String, String>()
        val prior = dev.po4yka.chur.app.publicshell.Calculation("2 + 3", "5")
        val next = dev.po4yka.chur.app.publicshell.Calculation("1 + 1", "2")
        val persisted = dev.po4yka.chur.app.publicshell.PublicUtilityStore(files::get, files::put)
        persisted.saveHistory(listOf(prior))
        var failFirstRead = true
        val store = dev.po4yka.chur.app.publicshell.PublicUtilityStore(read = { key ->
            if (key == "calculator" && failFirstRead) {
                failFirstRead = false
                throw java.io.IOException("History is temporarily unavailable")
            }
            files[key]
        }, write = files::put)
        present(content = {
            CompositionLocalProvider(dev.po4yka.chur.app.publicshell.LocalPublicUtilities provides store) {
                CalculatorScreen(onOpenSettings = {})
            }
        }) { f ->
            assertTrue(f.await { f.has("History is unavailable. Its saved data has not been changed.") })
            f.click("1")
            f.click("Add")
            f.click("1")
            f.click("Equals")
            assertTrue(f.await { f.has("Calculator result: 2") })
            assertEquals(listOf(next, prior), persisted.history())
        }
    }

    @Test
    fun calculator_consumes_exact_code_only_on_equals_without_history() {
        var entries = 0
        val epoch = mutableStateOf(0L)
        present(content = { CalculatorScreen(onOpenSettings = {}, inputEpoch = epoch.value, onSubmitCode = { if (it == "01234567") { entries++; true } else false }) }) { f ->
            f.click("2")
            f.click("Add")
            for (digit in "01234567") f.click(digit.toString())
            f.click("Equals")
            assertEquals(0, entries)
            f.click("Clear all")
            for (digit in "01234567") f.click(digit.toString())
            assertEquals(0, entries)
            f.main { epoch.value++ }
            assertTrue(f.await { f.has("Calculator result: 0") })
            f.click("Equals")
            assertEquals(0, entries)
            for (digit in "01234567") f.click(digit.toString())
            f.click("Equals")
            assertEquals(1, entries)
            assertTrue(f.await { f.has("Calculator result: 0") })
            f.click("History")
            assertFalse(f.has("01234567"))
            assertTrue(f.await { f.has("1234569") })
        }
    }

    @Test
    fun discreet_settings_offer_storage_and_accessible_recovery_only() {
        var opens = 0
        var backs = 0
        present(content = {
            PublicSettingsScreen(onBack = { backs++ }, onOpenVault = { opens++ },
                onEncryptExternalFiles = { error("Archive action is hidden in discreet mode") }, discreet = true)
        }) { f ->
            assertFalse(f.has("Encrypt external files"))
            assertFalse(f.has(Disclosure.VAULT_ENTRY))
            assertTrue(f.isSelected("Light"))
            f.reveal("Dark")
            f.gesture("Dark", 0f, 0f, 80)
            assertTrue(f.isSelected("Dark"))
            f.click("System")
            assertTrue(f.isSelected("System"))
            f.click("About")
            val version = "Version " + dev.po4yka.chur.app.publicshell.PublicPresentation.version
            f.hold(version)
            assertEquals(1, opens)
            f.assertLabelFits(version)
            f.capture("public-settings-320-font2.png")
            f.click("Back")
            assertEquals(1, backs)
        }
    }

    @Test
    fun gallery_date_search_filters_public_media_and_forgets_interrupted_input() {
        val epoch = mutableStateOf(0L)
        val photos = listOf(PublicCameraPhoto("a", "First photo", day = "20270101"), PublicCameraPhoto("b", "Other photo", day = "20270102"))
        present(scale = 1f, content = {
            CameraScreen(null, false, false, null, false, {}, {}, onOpenSettings = {}, photos = photos, inputEpoch = epoch.value)
        }) { f ->
            f.hold("Gallery")
            assertTrue(f.await { f.has("Date (YYYYMMDD)") })
            assertFalse(f.has("Access code"))
            f.enterNoteText("01234567")
            f.main { epoch.value++ }
            assertTrue(f.await { !f.has("Date (YYYYMMDD)") })
            f.hold("Gallery")
            assertTrue(f.await { f.has("Date (YYYYMMDD)") })
            f.enterNoteText("20270103")
            f.confirm("Find")
            assertTrue(f.await { f.has("No photos or videos on this date.") })
            f.enterNoteText("20270101")
            f.confirm("Find")
            assertTrue(f.await { f.has("First photo") })
            assertFalse(f.has("Other photo"))
            f.click("All photos · 20270101")
            assertTrue(f.await { f.has("Other photo") })
        }
    }

    @Test
    fun camera_discloses_before_capture_and_confirms_gallery_deletion() {
        val selected = mutableStateOf<String?>(null)
        val acknowledged = mutableStateOf(false)
        val photos = mutableStateOf(listOf(PublicCameraPhoto("sample", "Public sample photo")))
        val preview = Bitmap.createBitmap(96, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF2764A5.toInt()) }.asImageBitmap()
        var captures = 0
        var deletes = 0
        present(content = {
            CameraScreen(preview = preview, hasCapture = false, busy = false, message = null,
                showFirstWriteDisclosure = !acknowledged.value, onAcknowledgeDisclosure = { acknowledged.value = true },
                onCapture = { captures++ }, onOpenSettings = {}, photos = photos.value, selectedPhotoId = selected.value,
                thumbnail = { preview }, onOpenPhoto = { selected.value = it }, onClosePhoto = { selected.value = null },
                onDeletePhoto = { deletes++; photos.value = photos.value.filterNot { p -> p.id == it }; selected.value = null })
        }) { f ->
            f.click("Take photo")
            assertTrue(f.await { f.has("Data storage") })
            assertEquals(0, captures)
            f.capture("public-camera-disclosure-320-font2.png", dialogTitle = "Data storage")
            f.click("Cancel")
            assertFalse(acknowledged.value)
            f.click("Take photo")
            f.click("Got it")
            assertTrue(acknowledged.value)
            f.click("Take photo")
            assertTrue(f.await { captures == 1 })
            f.capture("public-camera-320-font2.png")
            f.click("Gallery")
            f.click("Public sample photo")
            assertEquals("sample", selected.value)
            f.click("Delete")
            assertTrue(f.await { f.has("Delete selected files?") })
            f.click("Cancel")
            assertEquals(0, deletes)
            f.click("Delete")
            f.capture("public-camera-delete-320-font2.png", dialogTitle = "Delete selected files?")
            f.confirm("Delete")
            assertEquals(1, deletes)
            assertTrue(photos.value.isEmpty())
        }
    }

    @Test
    fun silent_video_status_does_not_overlap_permission_message() {
        val status = "Microphone access is off. Video will have no sound."
        present(content = {
            CameraScreen(preview = null, hasCapture = false, busy = false, message = status,
                showFirstWriteDisclosure = false, onAcknowledgeDisclosure = {}, onCapture = {},
                onOpenSettings = {}, videoMode = true, sound = false)
        }) { f ->
            assertTrue(f.await { f.has(status) && f.has("No sound") })
            f.assertVerticallySeparated(status, "No sound")
            f.assertLabelFits(status)
            f.assertLabelFits("Controls")
            f.capture("public-camera-microphone-denied-320-font2.png")
        }
    }

    @Test
    fun camera_settings_and_save_retry_do_not_cover_the_permission_message() {
        val status = "Camera permission is off. Enable it in system Settings."
        present(content = {
            CameraScreen(null, false, false, status, false, {}, {}, onOpenSettings = {},
                previewActions = {
                    androidx.compose.material3.Button(onClick = {}) { androidx.compose.material3.Text("System settings") }
                    androidx.compose.material3.Button(onClick = {}) { androidx.compose.material3.Text("Retry save") }
                })
        }) { f ->
            assertTrue(f.await { f.has(status) && f.has("System settings") && f.has("Retry save") })
            f.assertVerticallySeparated("System settings", "Retry save")
            f.assertLabelFits("System settings")
            f.reveal(status)
            f.assertVerticallySeparated("Retry save", status)
            f.assertLabelFits(status)
            f.capture("public-camera-settings-320-font2.png")
        }
    }

    @Test
    fun note_cards_stay_centered_and_readable_with_long_titles_and_a_large_list() {
        val title = "Train reservations and connections for the journey home ".repeat(4).trim()
        val notes = List(1000) { index ->
            dev.po4yka.chur.notes.Note("$index", if (index == 0) title else "Trip $index",
                "Meet at the station.\nPlatform 12.\nAllow time to change trains.", 1000L - index)
        }
        for ((width, measure) in listOf(390 to 358, 599 to 567, 600 to 552, 768 to 672, 1440 to 672)) {
            present(width = width, height = 844, scale = 1f, content = {
                NotesScreen(notes = notes, query = "", onQueryChange = {}, onOpen = {}, onCreate = {}, onOpenSettings = {})
            }) { f ->
                assertTrue(f.await { f.has(title) && f.has("Trip 1") })
                val first = f.bounds(title, inRoot = true)
                val next = f.bounds("Trip 1", inRoot = true)
                val density = f.activity.resources.displayMetrics.density
                assertEquals(measure * density, first.width, 2f)
                assertEquals(width * density / 2, first.center.x, 2f)
                assertEquals(first.left, next.left, 1f)
                assertTrue(next.top - first.bottom >= 8 * density - 1)
                assertFalse(f.has("Trip 999"))
                f.capture("notes-list-$width.png")
            }
        }
    }

    @Test
    fun public_screens_render_in_both_languages_themes_and_adaptive_sizes() {
        val original = java.util.Locale.getDefault()
        val originalList = android.os.LocaleList.getDefault()
        try {
            for (language in listOf("en", "ru")) for (dark in listOf(false, true)) {
                java.util.Locale.setDefault(java.util.Locale.forLanguageTag(language))
                android.os.LocaleList.setDefault(android.os.LocaleList(java.util.Locale.forLanguageTag(language)))
                for ((width, height) in listOf(320 to 640, 640 to 320, 700 to 800)) {
                    val suffix = "$language-${if (dark) "dark" else "light"}-$width-$height"
                    present(width, height, 1f, dark, language, content = { CalculatorScreen(onOpenSettings = {}) }) { f ->
                        f.click("2"); f.click(if (language == "ru") "Прибавить" else "Add")
                        f.capture("matrix-calculator-$suffix.png")
                    }
                    present(width, height, 1f, dark, language, content = { NotesScreen(notes = emptyList(), query = "", onQueryChange = {}, onOpen = {}, onCreate = {}, onOpenSettings = {}) }) { f ->
                        assertTrue(f.await { f.has(if (language == "ru") "Поиск заметок" else "Search notes") })
                        f.capture("matrix-notes-$suffix.png")
                    }
                    present(width, height, 1f, dark, language, content = { CameraScreen(preview = null, hasCapture = false, busy = false, message = null,
                        showFirstWriteDisclosure = false, onAcknowledgeDisclosure = {}, onCapture = {}, onOpenSettings = {}) }) { f ->
                        f.click(if (language == "ru") "Снять фото" else "Take photo")
                        f.capture("matrix-camera-$suffix.png")
                    }
                }
            }
        } finally { java.util.Locale.setDefault(original); android.os.LocaleList.setDefault(originalList) }
    }

    private fun present(width: Int = 320, height: Int = 640, scale: Float = 2f, dark: Boolean = false, language: String = "en", nativeSurface: Boolean = false, content: @Composable () -> Unit, test: (Fixture) -> Unit) {
        val activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        try {
            val f = Fixture(activity)
            f.main {
                android.os.LocaleList.setDefault(android.os.LocaleList(java.util.Locale.forLanguageTag(language)))
                val density = activity.resources.displayMetrics.density
                val config = Configuration(activity.resources.configuration).apply {
                    screenWidthDp = width; screenHeightDp = height; fontScale = scale; setLocale(java.util.Locale.forLanguageTag(language))
                }
                val context = ContextThemeWrapper(activity, activity.theme).apply { applyOverrideConfiguration(config) }
                f.view = ComposeView(context).apply {
                    if (!nativeSurface) setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                    setContent {
                        val rememberStore = androidx.compose.runtime.remember { dev.po4yka.chur.app.publicshell.PublicUtilityStore().apply { setAppearance(if (dark) "dark" else "light") } }
                        CompositionLocalProvider(LocalDensity provides Density(density, scale), LocalConfiguration provides config) {
                            dev.po4yka.chur.app.publicshell.PublicUtilityTheme(rememberStore, content)
                        }
                    }
                }
                activity.setContentView(FrameLayout(activity).apply {
                    addView(f.view, FrameLayout.LayoutParams((width * density).toInt(), (height * density).toInt()))
                })
            }
            test(f)
        } finally { instrumentation.runOnMainSync { activity.finish() } }
    }

    private inner class Fixture(val activity: MainActivity) {
        lateinit var view: ComposeView
        fun main(action: () -> Unit) = instrumentation.runOnMainSync(action)
        fun bounds(label: String, inRoot: Boolean = false): androidx.compose.ui.geometry.Rect {
            var result: androidx.compose.ui.geometry.Rect? = null
            main { result = find(label)?.let { if (inRoot) it.boundsInRoot else it.boundsInWindow } }
            return requireNotNull(result)
        }
        fun gesture(label: String, dx: Float, dy: Float, duration: Long, startOffsetY: Float = 0f) {
            assertTrue("The gesture needs the activity window", await { view.hasWindowFocus() })
            frames()
            val origin = bounds(label).center + androidx.compose.ui.geometry.Offset(0f, startOffsetY)
            val started = SystemClock.uptimeMillis()
            fun send(action: Int, x: Float, y: Float) {
                val event = android.view.MotionEvent.obtain(started, SystemClock.uptimeMillis(), action, x, y, 0)
                try { instrumentation.sendPointerSync(event) } finally { event.recycle() }
            }
            send(android.view.MotionEvent.ACTION_DOWN, origin.x, origin.y)
            val stationary = dx == 0f && dy == 0f
            if (stationary) {
                val remaining = started + duration - SystemClock.uptimeMillis()
                if (remaining > 0) SystemClock.sleep(remaining)
            } else repeat(10) { i ->
                SystemClock.sleep(duration / 10)
                send(android.view.MotionEvent.ACTION_MOVE, origin.x + dx * (i + 1) / 10, origin.y + dy * (i + 1) / 10)
            }
            val held = SystemClock.uptimeMillis() - started
            send(android.view.MotionEvent.ACTION_UP, origin.x + dx, origin.y + dy)
            if (stationary) {
                val threshold = android.view.ViewConfiguration.getLongPressTimeout()
                assertTrue("Expected a ${duration}ms stationary gesture, delivered ${held}ms", held >= duration &&
                    (held >= threshold) == (duration >= threshold))
            }
            frames()
        }
        private fun textures(): List<android.view.TextureView> {
            val result = mutableListOf<android.view.TextureView>()
            fun visit(node: View) {
                if (node is android.view.TextureView) result += node
                if (node is ViewGroup) for (i in 0 until node.childCount) visit(node.getChildAt(i))
            }
            visit(view)
            return result
        }
        fun textureCount(): Int { var count = 0; main { count = textures().size }; return count }
        fun observeTextureFrames(count: java.util.concurrent.atomic.AtomicInteger) = main {
            val texture = textures().single()
            val delegate = requireNotNull(texture.surfaceTextureListener)
            texture.surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener by delegate {
                override fun onSurfaceTextureUpdated(surface: android.graphics.SurfaceTexture) {
                    delegate.onSurfaceTextureUpdated(surface)
                    count.incrementAndGet()
                }
            }
        }
        fun assertPetEyesVisible() {
            var captured = false
            assertTrue("Both open eyes must be visible on the native face", await {
                var frame: android.graphics.Bitmap? = null
                main { frame = textures().singleOrNull()?.getBitmap(100, 100) }
                val bitmap = frame ?: return@await false
                try {
                    if (!captured) {
                        File(requireNotNull(activity.getExternalFilesDir(null)), "pet-after-drag.png").outputStream().use {
                            captured = bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                        }
                    }
                    hasIvory(bitmap, 39..46, 39..50) && hasIvory(bitmap, 48..57, 44..55)
                } finally { bitmap.recycle() }
            })
        }
        private fun hasIvory(bitmap: android.graphics.Bitmap, xRange: IntRange, yRange: IntRange): Boolean {
            var count = 0
            for (y in yRange) for (x in xRange) {
                val pixel = bitmap.getPixel(x, y)
                val red = android.graphics.Color.red(pixel)
                val blue = android.graphics.Color.blue(pixel)
                if (android.graphics.Color.alpha(pixel) > 200 && red > 230 &&
                    android.graphics.Color.green(pixel) > 220 && blue > 200 && red - blue >= 8) count++
            }
            return count >= 6
        }
        fun assertSolidPetBackground() {
            frames()
            val decor = activity.window.decorView
            val screen = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
            try {
                val copied = CountDownLatch(1)
                var result = android.view.PixelCopy.ERROR_UNKNOWN
                android.view.PixelCopy.request(activity.window, screen, {
                    result = it
                    copied.countDown()
                }, android.os.Handler(android.os.Looper.getMainLooper()))
                assertTrue(copied.await(5, TimeUnit.SECONDS))
                assertEquals(android.view.PixelCopy.SUCCESS, result)
                val x = bounds("Treat").left.toInt() - 2
                val top = bounds("Settings").center.y.toInt()
                val bottom = bounds("Treat").center.y.toInt()
                val canvas = screen.getPixel(x, top)
                assertTrue("Pet background must be dark", android.graphics.Color.luminance(canvas) < .1)
                for (y in top..bottom step 4) assertEquals("Canvas at ($x,$y)", canvas, screen.getPixel(x, y))
            } finally { screen.recycle() }
        }
        fun assertPetVisible() {
            assertTrue("Pet must be visible in the composed screen, including its native surface", await {
                var bounds: androidx.compose.ui.geometry.Rect? = null
                main { bounds = find("Chur companion")?.boundsInWindow ?: find("Chur is sleeping")?.boundsInWindow }
                val region = bounds ?: return@await false
                val screen = instrumentation.uiAutomation.takeScreenshot() ?: return@await false
                try {
                    val canvas = screen.getPixel(region.left.toInt() + 2, region.center.y.toInt())
                    var visible = 0
                    val inset = region.width * .2f
                    for (y in (region.top + inset).toInt() until (region.bottom - inset).toInt() step 4) {
                        for (x in (region.left + inset).toInt() until (region.right - inset).toInt() step 4) {
                            if (x !in 0 until screen.width || y !in 0 until screen.height) continue
                            val pixel = screen.getPixel(x, y)
                            if (kotlin.math.abs(android.graphics.Color.red(pixel) - android.graphics.Color.red(canvas)) > 12) visible++
                        }
                    }
                    if (visible <= 30) File(requireNotNull(activity.getExternalFilesDir(null)), "pet-not-visible.png").outputStream().use { screen.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                    visible > 30
                } finally { screen.recycle() }
            })
        }
        fun await(timeoutMs: Long = 5_000, condition: () -> Boolean): Boolean {
            val deadline = SystemClock.uptimeMillis() + timeoutMs
            while (SystemClock.uptimeMillis() < deadline) {
                instrumentation.waitForIdleSync()
                if (condition()) return true
                SystemClock.sleep(30)
            }
            return condition()
        }
        private fun nodes(merged: Boolean = true) = WindowInspector.getGlobalWindowViews().flatMap { it.roots() }
            .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = merged) }
        private fun find(label: String) = nodes().firstOrNull { label in it.labels }
        fun has(label: String): Boolean { var found = false; main { found = find(label) != null }; return found }
        fun state(label: String): String? {
            var value: String? = null
            main { value = find(label)?.config?.getOrNull(SemanticsProperties.StateDescription) }
            return value
        }
        fun isSelected(label: String): Boolean {
            var selected = false
            main { selected = find(label)?.config?.getOrNull(SemanticsProperties.Selected) == true }
            return selected
        }
        fun reveal(label: String) {
            assertTrue("missing public control: $label", await { has(label) })
            repeat(8) {
                var visible = false
                main {
                    val node = requireNotNull(find(label))
                    val top = node.positionInWindow.y
                    val bottom = top + node.size.height
                    val window = WindowInspector.getGlobalWindowViews().first { root ->
                        root.roots().any { r -> r.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).any { it.id == node.id } }
                    }
                    val mainWindow = window === activity.window.decorView
                    val position = IntArray(2); view.getLocationInWindow(position)
                    val low = if (mainWindow) position[1] + view.height - 1f else window.height - 1f
                    val toolbar = label in listOf("Settings", "Back", "Calculator", "More", "History", "Change scene", "★  Catch stars")
                    val barHeight = 64 * view.resources.displayMetrics.density
                    val high = if (!mainWindow) 0f else position[1] + if (toolbar) 0f else barHeight
                    visible = top >= high && bottom <= low && bottom > top
                    if (mainWindow && label in listOf("History", "Change scene", "★  Catch stars")) {
                        val settings = requireNotNull(find("Settings")).boundsInWindow
                        assertTrue("Toolbar control must align with Settings", settings.center.y in top..bottom)
                        assertTrue("Toolbar controls must not overlap", node.boundsInWindow.right <= settings.left)
                    }
                    if (!visible) {
                        val scroll = nodes().firstOrNull { SemanticsActions.ScrollBy in it.config &&
                            it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null }
                        val delta = (top + bottom) / 2f - (high + low) / 2f
                        scroll?.config?.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(0f, delta)
                    }
                }
                if (visible) return
                frames()
            }
            throw AssertionError("public control did not scroll into view: $label")
        }
        fun click(label: String) {
            reveal(label)
            main {
                val node = nodes().first { label in it.labels && SemanticsActions.OnClick in it.config }
                assertTrue(node.config[SemanticsActions.OnClick].action?.invoke() == true)
            }
            frames()
        }
        fun enterNoteText(text: String) = main {
            val field = nodes().first { SemanticsActions.SetText in it.config }
            assertTrue(field.config[SemanticsActions.SetText].action?.invoke(AnnotatedString(text)) == true)
        }
        fun customAction(label: String, action: String): Boolean {
            var result = false
            main { result = requireNotNull(find(label)).config[SemanticsActions.CustomActions].single { it.label == action }.action() }
            return result
        }
        fun hold(label: String) {
            reveal(label)
            main { assertTrue(requireNotNull(find(label)).config[SemanticsActions.OnLongClick].action?.invoke() == true) }
        }
        fun confirm(label: String) {
            main { val node = nodes().last { label in it.labels && SemanticsActions.OnClick in it.config }; assertTrue(node.config[SemanticsActions.OnClick].action?.invoke() == true) }
        }
        fun assertDialogUsesAvailableWidth(title: String) = main {
            val dialog = WindowInspector.getGlobalWindowViews().single { window ->
                window !== activity.window.decorView && window.roots().any { root ->
                    root.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false).any { title in it.labels }
                }
            }
            assertEquals(activity.window.decorView.width, dialog.width)
        }
        fun assertVerticallySeparated(upper: String, lower: String) = main {
            val first = requireNotNull(find(upper)).boundsInWindow
            val second = requireNotNull(find(lower)).boundsInWindow
            assertTrue("Status labels overlap: $first and $second", first.bottom <= second.top)
        }
        fun assertLabelFits(label: String, expectedScale: Float = 2f, last: Boolean = false) = main {
            val matches = nodes(false).filter { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true &&
                SemanticsActions.GetTextLayoutResult in n.config }
            val node = if (last) matches.last() else matches.first()
            val layouts = mutableListOf<TextLayoutResult>()
            assertTrue(node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts) == true)
            assertTrue(layouts.isNotEmpty())
            for (layout in layouts) {
                val metrics = "label=$label, node=${node.boundsInWindow}, position=${node.positionInWindow}, " +
                    "nodeSize=${node.size}, layout=${layout.size}, constraints=${layout.layoutInput.constraints}, " +
                    "paragraphWidth=${layout.multiParagraph.width}, lines=${layout.lineCount}, " +
                    "widthOverflow=${layout.didOverflowWidth}, heightOverflow=${layout.didOverflowHeight}, " +
                    "font=${layout.layoutInput.style.fontSize}, scale=${layout.layoutInput.density.fontScale}"
                assertEquals("actual font scale; $metrics", expectedScale, layout.layoutInput.density.fontScale, 0.01f)
                assertEquals("every character must remain visible; $metrics", label.length,
                    layout.getLineEnd(layout.lineCount - 1, visibleEnd = true))
                for (line in 0 until layout.lineCount) {
                    assertFalse("the label must not be ellipsized; $metrics", layout.isLineEllipsized(line))
                    assertTrue("line $line must start inside the node; $metrics", layout.getLineLeft(line) >= -1f)
                    assertTrue("line $line must end inside the node; $metrics",
                        layout.getLineRight(line) <= node.boundsInWindow.width + 1f)
                }
                for (offset in label.indices) {
                    val box = layout.getBoundingBox(offset)
                    assertTrue("glyph $offset must fit horizontally: $box; $metrics",
                        box.left >= -1f && box.right <= node.boundsInWindow.width + 1f)
                    assertTrue("glyph $offset must fit vertically: $box; $metrics",
                        box.top >= -1f && box.bottom <= node.boundsInWindow.height + 1f)
                }
                assertFalse("the full height must fit; $metrics", layout.didOverflowHeight)
                assertTrue("the text node must not clip horizontally; $metrics",
                    layout.size.width <= node.boundsInWindow.width + 1f)
                assertTrue("the text node must not clip vertically; $metrics",
                    layout.size.height <= node.boundsInWindow.height + 1f)
            }
        }
        private fun frames() {
            val ready = CountDownLatch(1)
            main { view.postOnAnimation { view.postOnAnimation { ready.countDown() } } }
            assertTrue(ready.await(5, TimeUnit.SECONDS))
            instrumentation.waitForIdleSync()
        }
        fun capture(name: String, dialogTitle: String? = null) {
            val animatedPet = name.startsWith("pet-")
            if (animatedPet) assertPetVisible()
            frames()
            val bounds = Rect()
            main {
                val target = if (dialogTitle == null) view else WindowInspector.getGlobalWindowViews().first { root ->
                    root.roots().flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false) }
                        .any { dialogTitle in it.labels }
                }
                val point = IntArray(2); target.getLocationOnScreen(point)
                bounds.set(point[0], point[1], point[0] + target.width, point[1] + target.height)
            }
            val deadline = SystemClock.uptimeMillis() + 5_000
            var previous: Bitmap? = null
            var unchangedSince = 0L
            var settled = false
            try {
                while (SystemClock.uptimeMillis() < deadline) {
                    frames()
                    val screen = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
                    val current = try {
                        assertTrue(bounds.intersect(0, 0, screen.width, screen.height))
                        Bitmap.createBitmap(screen, bounds.left, bounds.top, bounds.width(), bounds.height())
                    } catch (error: Throwable) {
                        screen.recycle()
                        throw error
                    }
                    if (current !== screen) screen.recycle()
                    val now = SystemClock.uptimeMillis()
                    if (previous?.sameAs(current) == true) {
                        if (unchangedSince == 0L) unchangedSince = now
                    } else unchangedSince = 0L
                    previous?.recycle()
                    previous = current
                    if (animatedPet || unchangedSince != 0L && now - unchangedSince >= 200L) {
                        settled = true
                        break
                    }
                }
                assertTrue("public fixture pixels must finish animating before capture: $name", settled)
                val crop = requireNotNull(previous)
                val colors = mutableSetOf<Int>()
                for (y in 0 until crop.height step 4) for (x in 0 until crop.width step 4) colors += crop.getPixel(x, y)
                assertTrue("public fixture must render", colors.size > 16)
                File(requireNotNull(activity.getExternalFilesDir(null)), name).outputStream().use {
                    assertTrue(crop.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
            } finally { previous?.recycle() }
        }
    }
    private val SemanticsNode.labels get() = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
        config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    private fun View.roots(): List<ViewRootForTest> = buildList {
        if (this@roots is ViewRootForTest) add(this@roots)
        if (this@roots is ViewGroup) for (index in 0 until childCount) addAll(getChildAt(index).roots())
    }
}
