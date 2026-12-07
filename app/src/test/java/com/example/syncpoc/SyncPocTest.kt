package com.example.syncpoc

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SyncPocTest {

    /** Devices that share one group, all paired with the creator. */
    private fun groupOf(vararg names: String, leaderWins: Boolean = false, clock: (String) -> () -> Long = { { System.currentTimeMillis() } }): List<Replica> {
        val devices = names.map { Replica(it, clock(it)) }
        val g = devices[0].createGroup("trip", leaderWins)
        devices.drop(1).forEach { it.join(Invite(g.id, g.key, g.leader, g.leaderWins)) }
        return devices
    }

    private fun Replica.state(group: String = "trip") = groups.getValue(group).snapshot()

    private fun tick(start: Long = 1_000L): () -> Long { var t = start; return { t++ } }

    @Test
    fun bidirectionalSyncInOneSession() {
        val (a, b) = groupOf("A", "B")
        a.edit("trip", "e1", "title" to "Dinner", "amount" to "1200")
        b.edit("trip", "e2", "title" to "Cab", "amount" to "300")
        syncPair(a, b)
        assertEquals(a.state(), b.state())
        assertEquals(setOf("e1", "e2"), a.state().keys)
    }

    @Test
    fun concurrentEditsToDifferentFieldsBothSurvive() {
        val (a, b) = groupOf("A", "B")
        a.edit("trip", "e1", "title" to "Dinner", "amount" to "1200", "notes" to "")
        syncPair(a, b)
        a.edit("trip", "e1", "title" to "Team dinner")
        b.edit("trip", "e1", "notes" to "paid by card")
        syncPair(a, b)
        assertEquals(mapOf("title" to "Team dinner", "amount" to "1200", "notes" to "paid by card"), a.state()["e1"])
        assertEquals(a.state(), b.state())
    }

    @Test
    fun anyDeliveryOrderGivesTheSameState() {
        // Covers two bugs in the app's CrdtMergeEngine:
        // 1. it skips a field whose value is unchanged, so X(t1), X(t3), Y(t2) ends as Y on some phones;
        // 2. it drops a delete for an expense it has not seen yet, so the later create brings it back.
        val ops = listOf(
            Op("A", 1, Hlc(1, 0, "A"), "e1", mapOf("title" to "X")),
            Op("B", 1, Hlc(2, 0, "B"), "e1", mapOf("title" to "Y")),
            Op("C", 1, Hlc(3, 0, "C"), "e1", mapOf("title" to "X")),
            Op("D", 1, Hlc(4, 0, "D"), "e2", mapOf(DELETED to "true")),
            Op("A", 2, Hlc(1, 1, "A"), "e2", mapOf("title" to "Snacks")), // created before D deleted it
        )
        fun perms(l: List<Op>): List<List<Op>> = if (l.size <= 1) listOf(l) else l.flatMap { x -> perms(l - x).map { listOf(x) + it } }
        val results = perms(ops).map { order ->
            val g = Group("t", ByteArray(32), "A", false)
            var pending = order
            while (pending.isNotEmpty()) pending = pending.filterNot { g.apply(it) } // A's seq 2 waits for seq 1
            g.snapshot()
        }.toSet()
        assertEquals(1, results.size)
        assertEquals("X", results.single()["e1"]!!["title"])
        assertEquals("true", results.single()["e2"]!![DELETED])
    }

    @Test
    fun leaderWinsIsDeterministicRegardlessOfClock() {
        // Member B's clock runs far ahead, but the leader's edit still wins on every phone.
        val (a, b) = groupOf("A", "B", leaderWins = true, clock = { if (it == "B") tick(9_000_000) else tick() })
        a.edit("trip", "e1", "amount" to "500")
        syncPair(a, b)
        b.edit("trip", "e1", "amount" to "900")
        a.edit("trip", "e1", "amount" to "450")
        syncPair(b, a)
        assertEquals("450", a.state()["e1"]!!["amount"])
        assertEquals(a.state(), b.state())
    }

    @Test
    fun editAfterSeeingRemoteIsOrderedAfterItEvenWithSlowClock() {
        val (a, b) = groupOf("A", "B", clock = { if (it == "A") tick(5_000_000) else tick() })
        a.edit("trip", "e1", "title" to "from fast clock")
        syncPair(a, b)
        b.edit("trip", "e1", "title" to "B saw it, then edited") // B's wall clock is behind A's
        syncPair(a, b)
        assertEquals("B saw it, then edited", a.state()["e1"]!!["title"])
    }

    @Test
    fun replayingFramesIsHarmless() {
        val (a, b) = groupOf("A", "B")
        a.edit("trip", "e1", "title" to "Dinner")
        val frames = b.hello().flatMap { a.receive(it) }
        repeat(3) { frames.forEach { b.receive(it) } }
        assertEquals(a.state(), b.state())
        assertEquals(mapOf("A" to 1L), b.groups.getValue("trip").versionVector())
    }

    @Test
    fun multipleGroupsSyncTogetherAndNonMembersLearnNothing() {
        val a = Replica("A"); val b = Replica("B"); val c = Replica("C")
        val trip = a.createGroup("trip"); val flat = a.createGroup("flat")
        b.join(Invite(trip.id, trip.key, "A", false)); b.join(Invite(flat.id, flat.key, "A", false))
        c.join(Invite(flat.id, flat.key, "A", false)) // C is only in "flat"
        a.edit("trip", "e1", "title" to "Hotel")
        a.edit("flat", "rent", "amount" to "20000")
        syncPair(a, b)
        syncPair(c, a)
        assertEquals(a.state("trip"), b.state("trip"))
        assertEquals(a.state("flat"), b.state("flat"))
        assertEquals(a.state("flat"), c.state("flat"))
        assertFalse(c.groups.containsKey("trip"))
        // A stranger's frames are ignored, and the stranger ignores ours.
        val stranger = Replica("S").also { it.createGroup("other") }
        assertEquals(0, a.hello().sumOf { stranger.receive(it).size })
        assertEquals(0, stranger.hello().sumOf { a.receive(it).size })
    }

    @Test
    fun tamperedOrWrongKeyFramesAreDropped() {
        val (a, b) = groupOf("A", "B")
        a.edit("trip", "e1", "title" to "Dinner")
        val reply = b.hello().flatMap { a.receive(it) }.single()
        val flipped = reply.body.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        b.receive(Frame(reply.tag, flipped))
        assertTrue(b.state().isEmpty())
        b.receive(reply)
        assertEquals(a.state(), b.state())
    }

    @Test
    fun pairingSharesTheKeyOnlyWhenCodesMatch() {
        val host = Replica("H"); val g = host.createGroup("trip", leaderWins = true)
        host.edit("trip", "e1", "title" to "Fuel")
        val guest = Replica("G")

        val hk = Pairing.keyPair(); val gk = Pairing.keyPair()
        val commitment = Pairing.commit(hk.public.encoded)      // 1. host -> guest
        val guestPub = gk.public.encoded                          // 2. guest -> host
        val hostPub = hk.public.encoded                           // 3. host -> guest (reveal)
        assertArrayEquals(commitment, Pairing.commit(hostPub))    // guest checks the reveal
        val hostShared = Pairing.shared(hk, guestPub)
        val guestShared = Pairing.shared(gk, hostPub)
        assertEquals(Pairing.sas(hostShared), Pairing.sas(guestShared)) // users compare 6 digits

        val invite = Pairing.openInvite(guestShared, Pairing.sealInvite(hostShared, Invite(g.id, g.key, g.leader, g.leaderWins)))
        guest.join(invite)
        syncPair(guest, host)
        assertEquals(host.state(), guest.state())

        // A man in the middle ends up with a different code on each side.
        val mitm = Pairing.keyPair()
        assertNotEquals(Pairing.sas(Pairing.shared(hk, mitm.public.encoded)), Pairing.sas(Pairing.shared(gk, mitm.public.encoded)))
    }

    @Test
    fun randomGossipConvergesForEveryGroup() {
        repeat(20) { round ->
            val rnd = Random(round)
            val devices = (0 until 5).map { Replica("N$it") }
            val names = listOf("g0", "g1", "g2")
            names.forEachIndexed { i, name ->
                val g = devices[i].createGroup(name, leaderWins = rnd.nextBoolean())
                devices.filter { it !== devices[i] && rnd.nextInt(3) > 0 }
                    .forEach { it.join(Invite(g.id, g.key, g.leader, g.leaderWins)) }
            }
            repeat(300) {
                val d = devices.random(rnd)
                if (rnd.nextInt(4) == 0) {
                    syncPair(d, devices.random(rnd)) // partial, random-order gossip while people keep editing
                } else if (d.groups.isNotEmpty()) {
                    val g = d.groups.keys.random(rnd)
                    val e = "e${rnd.nextInt(8)}"
                    when (rnd.nextInt(6)) {
                        0 -> d.delete(g, e)
                        else -> d.edit(g, e, listOf("title", "amount", "notes").random(rnd) to "v${rnd.nextInt(1000)}")
                    }
                }
            }
            // Everyone meets everyone once in a random order, then once more: no central server needed.
            repeat(2) { devices.shuffled(rnd).forEach { x -> devices.shuffled(rnd).forEach { y -> if (x !== y) syncPair(x, y) } } }
            names.forEach { name ->
                val members = devices.filter { it.groups.containsKey(name) }
                val expected = members.first().state(name)
                members.forEach { assertEquals("round $round group $name", expected, it.state(name)) }
            }
        }
    }

    @Test
    fun exportImportKeepsStateAndClockAcrossRestart() {
        val (a, b) = groupOf("A", "B", clock = { tick() })
        a.edit("trip", "e1", "title" to "Dinner")
        b.edit("trip", "e1", "title" to "Late dinner")
        syncPair(a, b)
        val restarted = Replica("A", tick()) // wall clock went backwards after the restart
        restarted.import(a.export("trip"))
        assertEquals(a.state(), restarted.state())
        restarted.edit("trip", "e1", "title" to "after restart")
        syncPair(restarted, b)
        assertEquals("after restart", b.state()["e1"]!!["title"])
    }
}
