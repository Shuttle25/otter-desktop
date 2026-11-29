package app.ottermsg.desktop.ui.panel

import app.ottermsg.core.data.media.FileState
import app.ottermsg.core.data.media.SharedCounts
import app.ottermsg.core.database.model.AttachmentState
import app.ottermsg.desktop.platform.Browser
import app.ottermsg.desktop.ui.main.ANNA
import app.ottermsg.desktop.ui.main.AppWork
import app.ottermsg.desktop.ui.main.BORIS
import app.ottermsg.desktop.ui.main.FakeConversationStore
import app.ottermsg.desktop.ui.main.ME
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.util.Locale

class PanelModelTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun stop() = scope.cancel()

    private fun model(store: FakeConversationStore = FakeConversationStore(), groups: RecordingGroups = RecordingGroups(),
                      shared: FakeShared = FakeShared(), media: PanelMedia = PanelMedia()) =
        PanelModel(1, store, groups, shared, media, scope, io = Dispatchers.Unconfined, work = AppWork(scope),
            zone = ZoneOffset.UTC, locale = Locale.ENGLISH, clock = { 0L })

    private fun <T> until(timeoutMs: Long = 5_000, read: () -> T, ok: (T) -> Boolean): T = runBlocking {
        withTimeout(timeoutMs) { while (!ok(read())) kotlinx.coroutines.delay(10) }
        read()
    }

    @Test fun profileShowsTheContactAndCounts() {
        val shared = FakeShared()
        shared.photos.value = listOf(photoItem(3, 3_000), photoItem(2, 2_000))
        shared.files.value = listOf(fileItem(1, 1_000))
        val m = model(shared = shared)
        val p = until(read = { m.profile.value }) { it.loaded }
        assertEquals("Anna", p.name)
        assertEquals("anna", p.username)
        assertFalse(p.isGroup)
        assertEquals(SharedCounts(2, 1, 0, 0), until(read = { m.counts.value }) { it.total == 3 })
        assertEquals(listOf(3L, 2L, 1L), until(read = { m.previews.value }) { it.size == 3 }.map { it.localId })
        assertTrue(m.previews.value.last().file)
    }

    @Test fun muteToggleFlipsTheStoredFlagEachTap() {
        val store = FakeConversationStore()
        val m = model(store)
        m.toggleMute()
        until(read = { store.conv.value!!.muted }) { it }
        m.toggleMute()
        until(read = { store.conv.value!!.muted }) { !it }
        assertFalse(store.conv.value!!.muted)
    }

    @Test fun pagesAndTabsWithBack() {
        val m = model()
        assertEquals(PanelPage.Info, m.page.value)
        assertFalse(m.back())
        m.openMedia(MediaTab.FILES)
        assertEquals(PanelPage.Media(MediaTab.FILES), m.page.value)
        m.selectTab(MediaTab.LINKS)
        assertEquals(PanelPage.Media(MediaTab.LINKS), m.page.value)
        assertTrue(m.back())
        assertEquals(PanelPage.Info, m.page.value)
    }

    @Test fun fileSearchFiltersByName() {
        val shared = FakeShared()
        shared.files.value = listOf(fileItem(1, 1_000), fileItem(2, 2_000), fileItem(3, 3_000))
        val media = PanelMedia()
        media.fileRows.value = mapOf(1L to fileUi("Report.PDF"), 2L to fileUi("photo.zip"), 3L to fileUi("report-final.docx"))
        val m = model(shared = shared, media = media)
        until(read = { m.shared.files.value }) { s -> s?.sumOf { it.items.size } == 3 }
        m.shared.onQuery("  report ")
        val shown = until(read = { m.shared.files.value }) { s -> s?.sumOf { it.items.size } == 2 }!!
        assertEquals(listOf(1L, 3L), shown.flatMap { it.items }.map { it.item.localId }.sorted())
        m.shared.onQuery("nothing")
        until(read = { m.shared.files.value }) { it?.isEmpty() == true }
        m.shared.onQuery("")
        until(read = { m.shared.files.value }) { s -> s?.sumOf { it.items.size } == 3 }
    }

    @Test fun tabsBuildRowsWithSendersAndMonths() {
        val shared = FakeShared()
        val nov = 1_794_000_000_000L // 2026-11-07
        shared.photos.value = listOf(photoItem(5, nov, from = ME), photoItem(4, nov - 40L * 86_400_000))
        shared.links.value = listOf(linkItem(6, nov, "https://www.Example.org/a", "see https://www.Example.org/a"))
        shared.places.value = listOf(placeItem(7, nov))
        shared.files.value = listOf(fileItem(8, nov))
        val media = PanelMedia()
        media.photoRows.value = mapOf(5L to attachment(5), 4L to attachment(4, AttachmentState.REMOTE))
        media.fileRows.value = mapOf(8L to fileUi("setup.exe"))
        val m = model(shared = shared, media = media)
        val photos = until(read = { m.shared.photos.value }) { it?.size == 2 }!!
        assertEquals(listOf("November 2026", "September 2026"), photos.map { it.title })
        assertNull(photos[0].items[0].sender) // «Вы»
        assertEquals(FileState.READY, photos[0].items[0].state)
        assertEquals("Anna", photos[1].items[0].sender)
        assertEquals(FileState.REMOTE, photos[1].items[0].state)
        val link = until(read = { m.shared.links.value }) { it?.isNotEmpty() == true }!![0].items[0]
        assertEquals("example.org", link.domain)
        val place = until(read = { m.shared.places.value }) { it?.isNotEmpty() == true }!![0].items[0]
        assertEquals("55.75580, 37.61730", place.coords)
        assertEquals(PlaceStatus.PIN, place.status)
        val file = until(read = { m.shared.files.value }) { it?.isNotEmpty() == true }!![0].items[0]
        assertTrue(file.risky)
    }

    @Test fun adminSeesMemberActionsOthersDoNot() {
        val admin = model(groupStore(admins = setOf(ME)))
        val g = until(read = { admin.group.value }) { it.loaded && it.members.isNotEmpty() }
        assertEquals(listOf("Me", "Anna", "Boris"), g.members.map { it.name })
        assertTrue(g.members[0].isMe)
        assertTrue(g.iAmAdmin && g.canManage)
        assertEquals(emptyList<MemberAction>(), memberActions(g, g.members[0])) // never to oneself
        assertEquals(listOf(MemberAction.MAKE_ADMIN, MemberAction.REMOVE), memberActions(g, g.members[1]))

        val plain = model(groupStore(admins = setOf(ANNA)))
        val p = until(read = { plain.group.value }) { it.loaded && it.members.isNotEmpty() }
        assertEquals(listOf("Me", "Anna", "Boris"), p.members.map { it.name }) // me first, then admins
        assertFalse(p.canManage)
        p.members.forEach { assertEquals(emptyList<MemberAction>(), memberActions(p, it)) }
        val anna = p.members.first { it.admin }
        assertEquals(listOf(MemberAction.REMOVE_ADMIN, MemberAction.REMOVE), memberActions(p.copy(iAmAdmin = true), anna))
    }

    @Test fun adminActionsReachTheGroupStore() {
        val groups = RecordingGroups()
        val m = model(groupStore(admins = setOf(ME)), groups)
        val g = until(read = { m.group.value }) { it.loaded && it.members.isNotEmpty() }
        m.perform(MemberAction.MAKE_ADMIN, g.members[1])
        m.perform(MemberAction.REMOVE, g.members[2])
        m.perform(MemberAction.REMOVE, g.members[0]) // ignored: not offered for oneself
        m.rename(" New name ")
        m.rename("Family") // unchanged: nothing
        until(read = { groups.calls.size }) { it == 3 }
        assertEquals(listOf("admin anna true", "remove boris", "rename New name"), groups.calls)
    }

    @Test fun nonAdminCannotRenameOrAdd() {
        val groups = RecordingGroups()
        val m = model(groupStore(admins = setOf(ANNA)), groups)
        until(read = { m.group.value }) { it.loaded && it.members.isNotEmpty() }
        m.rename("Other")
        m.startAdding()
        assertNull(m.adding.value)
        Thread.sleep(100)
        assertEquals(emptyList<String>(), groups.calls)
    }

    @Test fun leaveAsksFirstAndTheLastAdminPicksASuccessor() {
        val groups = RecordingGroups()
        val other = model(groupStore(admins = setOf(ME, ANNA)), groups)
        until(read = { other.group.value }) { it.loaded && it.members.isNotEmpty() }
        other.askLeave()
        assertEquals(LeaveStep.CONFIRM, other.leave.value)
        other.dismissLeave()
        assertNull(other.leave.value)
        Thread.sleep(50)
        assertEquals(emptyList<String>(), groups.calls) // dismissed: nothing sent
        other.askLeave(); other.confirmLeave()
        until(read = { groups.calls.toList() }) { it == listOf("leave") }

        val lastGroups = RecordingGroups()
        val last = model(groupStore(admins = setOf(ME)), lastGroups)
        until(read = { last.group.value }) { it.loaded && it.members.isNotEmpty() }
        last.askLeave()
        assertEquals(LeaveStep.PICK_ADMIN, last.leave.value)
        last.confirmLeave() // not the confirmation step: ignored
        last.leaveAfterPromoting(BORIS)
        until(read = { lastGroups.calls.toList() }) { it == listOf("admin boris true", "leave") }

        val gone = model(groupStore(iAmMember = false))
        until(read = { gone.group.value }) { it.loaded }
        gone.askLeave()
        assertNull(gone.leave.value)
    }

    @Test fun refusedChangeShowsTheErrorNote() {
        val groups = RecordingGroups().apply { fail = IllegalStateException("rights") }
        val m = model(groupStore(admins = setOf(ME)), groups)
        until(read = { m.group.value }) { it.loaded && it.members.isNotEmpty() }
        m.rename("X")
        until(read = { m.error.value }) { it }
        m.dismissError()
        assertFalse(m.error.value)
    }

    @Test fun addMembersOffersOnlyContactsOutsideTheGroup() {
        val groups = RecordingGroups()
        val m = model(groupStore(admins = setOf(ME)), groups)
        until(read = { m.group.value }) { it.loaded && it.members.isNotEmpty() }
        m.startAdding()
        val a = until(read = { m.adding.value }) { it?.contacts?.isNotEmpty() == true }!!
        assertEquals(listOf("Vera"), a.contacts.map { it.name })
        assertFalse(a.canAdd)
        m.toggleAdd(VERA)
        assertTrue(m.adding.value!!.canAdd)
        m.confirmAdd()
        until(read = { groups.calls.toList() }) { it == listOf("add vera") }
        until(read = { m.adding.value }) { it == null }
    }

    @Test fun onlyWebLinksAreBrowsable() {
        assertEquals("https://example.org/a", Browser.browsable("https://example.org/a").toString())
        assertEquals("http://x.ru", Browser.browsable("HTTP://x.ru")?.toString()?.lowercase())
        assertNull(Browser.browsable("javascript:alert(1)"))
        assertNull(Browser.browsable("file:///etc/passwd"))
        assertNull(Browser.browsable("https:///nohost"))
        assertNull(Browser.browsable("not a url"))
    }

    @Test fun groupWritesRunOneAfterAnotherInTapOrder() {
        val groups = RecordingGroups().apply { setAdminDelayMs = 300 }
        val m = model(groupStore(admins = setOf(ME, BORIS)), groups) // another admin: leaving needs only the confirmation
        val g = until(read = { m.group.value }) { it.loaded && it.members.isNotEmpty() }
        m.perform(MemberAction.MAKE_ADMIN, g.members.first { it.name == "Anna" }) // slow
        m.askLeave(); m.confirmLeave() // made while the first is still being written
        until(read = { groups.spans.toList() }) { it.size == 4 }
        assertEquals(listOf("start admin", "end admin", "start leave", "end leave"), groups.spans.toList())
        assertEquals(listOf("admin anna true", "leave"), groups.calls)
    }

    @Test fun aFinishedAddClosesOnlyItsOwnDialog() {
        val groups = RecordingGroups()
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val slow = object : app.ottermsg.core.data.group.GroupStore by groups {
            override suspend fun addMembers(groupId: ByteArray, users: List<ByteArray>) { gate.await(); groups.addMembers(groupId, users) }
        }
        val m = PanelModel(1, groupStore(admins = setOf(ME)), slow, FakeShared(), PanelMedia(), scope, io = Dispatchers.Unconfined,
            work = AppWork(scope), zone = ZoneOffset.UTC, locale = Locale.ENGLISH, clock = { 0L })
        until(read = { m.group.value }) { it.loaded && it.members.isNotEmpty() }
        m.startAdding()
        until(read = { m.adding.value }) { it?.contacts?.isNotEmpty() == true }
        m.toggleAdd(VERA); m.confirmAdd()
        m.closeAdding(); m.startAdding() // a new dialog while the first add is still being written
        until(read = { m.adding.value }) { it?.contacts?.isNotEmpty() == true }
        gate.complete(Unit)
        until(read = { groups.calls.toList() }) { it == listOf("add vera") }
        Thread.sleep(100)
        assertTrue(m.adding.value != null) // the newer dialog stays open
    }

    @Test fun addWithoutAGroupDoesNothing() {
        val m = model() // a 1:1 chat: no group id
        m.confirmAdd()
        assertNull(m.adding.value)
    }
}
