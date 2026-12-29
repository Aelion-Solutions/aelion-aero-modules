package com.aelion.plugins.party;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.aelion.plugins.party.FakeProxy.FakePlayer;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PartyModuleTest {

    private final FakeProxy proxy = new FakeProxy();
    private final FakePlayer alex = proxy.join("Alex", "lobby-1");
    private final FakePlayer ben = proxy.join("Ben", "lobby-1");
    private final FakePlayer cleo = proxy.join("Cleo", "lobby-2");
    private final FakePlayer dora = proxy.join("Dora", "lobby-1");

    @BeforeEach
    void alexLeadsBenAndCleo() throws Exception {
        proxy.freeSlots.put("sky-1", 8);
        proxy.freeSlots.put("lobby-1", 100);
        invite(alex, ben);
        invite(alex, cleo);
        forget();
    }

    @Test
    void inviteCanBeAcceptedWithTheButton() throws Exception {
        alex.run("party invite Dora");

        assertEquals(List.of("/party accept Alex", "/party deny Alex"), dora.buttons);
        dora.run("party accept Alex");

        assertEquals(List.of("joined Dora"), cleo.read());
    }

    @Test
    void onlyTheLeaderInvites() throws Exception {
        ben.run("party invite Dora");

        assertEquals(List.of("not-leader"), ben.read());
        assertTrue(dora.received.isEmpty());
    }

    @Test
    void declinedInviteCannotBeRepeatedRightAway() throws Exception {
        alex.run("party invite Dora");
        dora.run("party deny");
        alex.read();
        dora.read();

        alex.run("party invite Dora");
        dora.run("party accept Alex");

        assertEquals(List.of("invite-pending"), alex.read());
        assertEquals(List.of("no-invite"), dora.read());
    }

    @Test
    void sizeLimitCountsWhenAcceptingAndGrowsWithThePermission() throws Exception {
        FakePlayer emil = proxy.join("Emil", "lobby-1");
        proxy.settings.put("max-size", 4);
        alex.run("party invite Dora");
        alex.run("party invite Emil");
        dora.run("party accept");
        emil.read();

        emil.run("party accept");
        assertEquals(List.of("party-full 4"), emil.read());

        alex.permissions.add("aelion.party.size.12");
        emil.run("party accept");
        assertEquals(List.of("joined Emil"), emil.read());
    }

    @Test
    void nextOnlineMemberLeadsWhenTheLeaderLeaves() throws Exception {
        proxy.leave(ben);
        forget();

        alex.run("party leave");

        assertEquals(List.of("left Alex"), alex.read());
        assertEquals(List.of("left Alex", "promoted Cleo"), cleo.read());
    }

    @Test
    void lastMemberIsNotLeftInAParty() throws Exception {
        alex.run("party kick Ben");
        forget();

        cleo.run("party leave");

        assertEquals(List.of("left Cleo", "disbanded"), alex.read());
        alex.run("party list");
        assertEquals(List.of("no-party"), alex.read());
    }

    @Test
    void memberWhoReconnectsInTimeStays() throws Exception {
        proxy.leave(ben);
        proxy.advance(60);
        proxy.join("Ben", "lobby-1");
        proxy.leave(ben);
        proxy.advance(100);
        proxy.join("Ben", "lobby-1");
        proxy.advance(300);
        ben.read();

        ben.run("p hi");
        assertEquals(List.of("Ben: hi"), cleo.received.subList(cleo.received.size() - 1, cleo.received.size()));

        proxy.leave(ben);
        proxy.advance(120);
        assertTrue(cleo.received.contains("left Ben"));
    }

    @Test
    void chatReachesOnlyThePartyAndCannotBeColoured() throws Exception {
        ben.run("p §chello {player}");

        assertEquals(List.of("Ben: chello {player}"), alex.read());
        assertTrue(dora.received.isEmpty());
    }

    @Test
    void lobbyMembersFollowTheLeaderIntoAGame() {
        proxy.click(alex, "sky-1");
        proxy.advance(10);

        assertEquals(List.of("sky-1", "sky-1", "sky-1", "lobby-1"), servers());
        assertTrue(ben.received.isEmpty());
    }

    @Test
    void membersOnTheLeadersServerFollowToTheNextRound() {
        proxy.freeSlots.put("sky-2", 8);
        alex.server = "sky-1";
        ben.server = "sky-1";

        proxy.click(alex, "sky-2");

        assertEquals("sky-2", ben.server);
        assertEquals("sky-2", cleo.server);
    }

    @Test
    void memberInAnotherRoundStaysAndCanJoin() throws Exception {
        ben.server = "sky-2";
        proxy.click(alex, "sky-1");
        proxy.advance(10);

        assertEquals("sky-2", ben.server);
        assertEquals(List.of("/party join"), ben.buttons);
        ben.run("party join");
        assertEquals("sky-1", ben.server);
    }

    @Test
    void lobbySwitchPullsNobody() {
        proxy.click(alex, "lobby-3");
        proxy.advance(10);

        assertEquals(List.of("lobby-3", "lobby-1", "lobby-2", "lobby-1"), servers());
        assertTrue(ben.received.isEmpty());
    }

    @Test
    void membersMoveOnTheirOwn() {
        proxy.click(ben, "sky-1");

        assertEquals(List.of("lobby-1", "sky-1", "lobby-2", "lobby-1"), servers());
    }

    @Test
    void fullRoundLooksForAnotherOneForEverybody() {
        proxy.freeSlots.put("sky-1", 2);
        proxy.freeSlots.put("sky-2", 3);

        proxy.click(alex, "sky-1");

        assertEquals(List.of("sky-2", "sky-2", "sky-2", "lobby-1"), servers());
    }

    @Test
    void partyWaitsTogetherWhenNoRoundHasRoom() {
        proxy.freeSlots.put("sky-1", 2);

        proxy.click(alex, "sky-1");

        assertEquals(List.of(List.of("Alex", "Ben", "Cleo")), proxy.queued);
        assertEquals("lobby-1", alex.server);

        // The queue moves everyone itself, so the module must not move Ben a second time.
        proxy.freeSlots.put("sky-1", 8);
        proxy.slow.add("Ben");
        proxy.moveByAero(alex, "sky-1");
        proxy.moveByAero(ben, "sky-1");
        proxy.moveByAero(cleo, "sky-1");
        proxy.slow.clear();
        proxy.advance(2);
        assertEquals(List.of("sky-1", "lobby-1", "sky-1", "lobby-1"), servers());
    }

    @Test
    void leavingThePartyAlsoLeavesItsPlaceInTheQueue() throws Exception {
        alex.run("party kick Ben");
        assertEquals(List.of("Ben"), proxy.leftQueue);

        alex.run("party disband");
        assertEquals(List.of("Ben", "Alex", "Cleo"), proxy.leftQueue);
    }

    @Test
    void leaderIsFreeAgainAfterArrivingEvenIfAMemberIsStillConnecting() {
        proxy.slow.add("Cleo");
        proxy.click(alex, "sky-1");
        assertEquals("sky-1", alex.server);

        proxy.click(alex, "lobby-1");
        assertEquals("lobby-1", alex.server);

        proxy.finishConnecting();
        assertFalse(alex.received.contains("move-running"));
    }

    @Test
    void secondClickDuringAMoveIsIgnoredForAWhile() {
        proxy.slow.add("Alex");
        proxy.click(alex, "sky-1");
        proxy.click(alex, "sky-1");
        assertEquals(List.of("move-running"), alex.read());

        proxy.advance(20);
        proxy.slow.clear();
        proxy.click(alex, "lobby-3");
        assertEquals("lobby-3", alex.server);
    }

    @Test
    void othersFollowWhenTheLeaderArrivesLate() {
        proxy.slow.add("Alex");
        proxy.moveByAero(alex, "sky-1");
        proxy.advance(2);
        alex.server = FakeProxy.BETWEEN;
        proxy.advance(2);
        assertEquals("lobby-1", ben.server);

        alex.server = "sky-1";
        proxy.advance(1);
        assertEquals("sky-1", ben.server);
    }

    @Test
    void membersStayWhenOnlyTheLeaderCannotConnect() {
        proxy.failing.add("Alex");
        proxy.click(alex, "sky-1");

        assertEquals(List.of("lobby-1", "sky-1", "sky-1", "lobby-1"), servers());
        assertEquals(List.of("move-leader-failed"), alex.read());
    }

    @Test
    void offlineMemberCannotLead() throws Exception {
        proxy.leave(ben);
        alex.read();

        alex.run("party promote Ben");

        assertEquals(List.of("not-online Ben"), alex.read());
    }

    @Test
    void openInvitationsAreLimited() throws Exception {
        for (int i = 0; i < 9; i++) {
            proxy.join("Guest" + i, "lobby-1");
            alex.read();
            alex.run("party invite Guest" + i);
        }
        assertEquals(List.of("too-many-invites"), alex.read());
    }

    @Test
    void othersFollowWhenAeroMovesOnlyTheLeader() {
        proxy.moveByAero(alex, "sky-1");
        proxy.advance(1);

        assertEquals(List.of("sky-1", "sky-1", "sky-1", "lobby-1"), servers());
    }

    @Test
    void memberWhoCannotConnectIsLeftOutAndCanBeWarped() throws Exception {
        proxy.failing.add("Cleo");
        proxy.click(alex, "sky-1");

        assertEquals("sky-1", ben.server);
        assertEquals("lobby-2", cleo.server);
        proxy.advance(10);
        assertEquals(List.of("move-left-behind Cleo"), alex.read());
        assertEquals(List.of("move-left-behind Cleo", "leader-elsewhere Alex sky-1 leader-elsewhere-join"), cleo.read());

        proxy.failing.clear();
        alex.run("party warp");
        assertEquals("sky-1", cleo.server);
    }

    @Test
    void membersFollowWhenAeroSendsTheLeaderOnDuringAMove() {
        proxy.freeSlots.put("sky-2", 8);
        proxy.slow.add("Ben");
        proxy.click(alex, "sky-1");
        proxy.slow.clear();
        assertEquals(List.of("sky-1", "lobby-1", "sky-1", "lobby-1"), servers());

        proxy.moveByAero(alex, "sky-2");
        proxy.advance(1);

        assertEquals(List.of("sky-2", "sky-2", "sky-2", "lobby-1"), servers());
    }

    @Test
    void warpDoesNotPullAnyoneOutOfARound() throws Exception {
        ben.server = "sky-1";

        alex.run("party warp");

        assertEquals("sky-1", ben.server);
        assertEquals("lobby-1", cleo.server);
        assertEquals(List.of("/party join"), ben.buttons);
    }

    @Test
    void leaderCanTryAgainAfterAFailedMove() {
        proxy.transfersBroken = true;
        proxy.click(alex, "sky-1");
        assertEquals(List.of("move-failed"), alex.read());
        assertFalse(proxy.warnings.isEmpty());

        proxy.transfersBroken = false;
        proxy.click(alex, "sky-1");
        assertEquals("sky-1", ben.server);
    }

    private void invite(FakePlayer leader, FakePlayer player) throws Exception {
        leader.run("party invite " + player.name);
        player.run("party accept " + leader.name);
    }

    private void forget() {
        for (FakePlayer player : List.of(alex, ben, cleo, dora)) {
            player.received.clear();
            player.buttons.clear();
        }
    }

    private List<String> servers() {
        return List.of(alex.server, ben.server, cleo.server, dora.server);
    }
}
