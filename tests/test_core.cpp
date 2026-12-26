// Sohel Ice Fishing - desktop autotest for the C++ core.
// Build (desktop):  g++ -std=c++17 -O2 -Isrc tests/test_core.cpp src/ice_core.cpp -o build/test_core
// Run:              ./build/test_core
#include "ice_core.h"

#include <cstdio>
#include <string>

using namespace ice;

static int g_total = 0;
static int g_pass = 0;

static void check(bool ok, const char* what, int line) {
    ++g_total;
    if (ok) {
        ++g_pass;
    } else {
        std::printf("FAIL line %d: %s\n", line, what);
    }
}
#define CHECK(cond) check((cond), #cond, __LINE__)

static int findSeg(int type) {
    const int* L = wheelLayout();
    for (int i = 0; i < WHEEL_SEGMENTS; ++i) {
        if (L[i] == type) return i;
    }
    return -1;
}

static int countSeg(int type) {
    const int* L = wheelLayout();
    int n = 0;
    for (int i = 0; i < WHEEL_SEGMENTS; ++i) {
        if (L[i] == type) ++n;
    }
    return n;
}

int main() {
    // ---- 1. wheel layout -------------------------------------------------
    CHECK(countSeg(SEG_WHITE) == 22);
    CHECK(countSeg(SEG_LIGHT_BLUE) == 22);
    CHECK(countSeg(SEG_BLUE_FISH) == 6);
    CHECK(countSeg(SEG_ORANGE_FISH) == 3);
    CHECK(countSeg(SEG_RED_FISH) == 1);
    CHECK(countSeg(SEG_WHITE) + countSeg(SEG_LIGHT_BLUE) + countSeg(SEG_BLUE_FISH) +
              countSeg(SEG_ORANGE_FISH) + countSeg(SEG_RED_FISH) == 54);

    const int segWhite = findSeg(SEG_WHITE);
    const int segLight = findSeg(SEG_LIGHT_BLUE);
    const int segBlue = findSeg(SEG_BLUE_FISH);
    const int segOrange = findSeg(SEG_ORANGE_FISH);
    const int segRed = findSeg(SEG_RED_FISH);
    CHECK(segWhite >= 0 && segLight >= 0 && segBlue >= 0 && segOrange >= 0 && segRed >= 0);

    // ---- 2. payout for every segment type -------------------------------
    {
        Game g(7);
        g.forceBadge(-1, 1);
        CHECK(g.placeBet(SPOT_WHITE, 100));
        SpinResult r = g.spinAt(segWhite);
        CHECK(r.won == 200);          // 2x total
        CHECK(r.type == SEG_WHITE);
        CHECK(g.balance() == 10000 - 100 + 200);
    }
    {
        Game g(7);
        g.forceBadge(-1, 1);
        g.placeBet(SPOT_LIGHT_BLUE, 100);
        CHECK(g.spinAt(segLight).won == 200);
    }
    {
        Game g(7);
        g.forceBadge(-1, 1);
        g.placeBet(SPOT_BLUE_FISH, 100);
        CHECK(g.spinAt(segBlue).won == 500);    // 5x total
    }
    {
        Game g(7);
        g.forceBadge(-1, 1);
        g.placeBet(SPOT_ORANGE_FISH, 100);
        CHECK(g.spinAt(segOrange).won == 1500);  // 15x total
    }
    {
        Game g(7);
        g.forceBadge(-1, 1);
        g.placeBet(SPOT_RED_FISH, 100);
        CHECK(g.spinAt(segRed).won == 5000);     // 50x total
    }

    // ---- 3. losing bets -------------------------------------------------
    {
        Game g(7);
        g.forceBadge(-1, 1);
        CHECK(g.placeBet(SPOT_BLUE_FISH, 100));
        SpinResult r = g.spinAt(segRed);
        CHECK(r.won == 0);
        CHECK(g.balance() == 9900);     // the 100 stake is gone
        CHECK(g.totalBet() == 0);       // bets cleared for the next round
        CHECK(r.net == -100);
    }

    // ---- 4. several bets in one round -----------------------------------
    {
        Game g(7);
        g.forceBadge(-1, 1);
        CHECK(g.placeBet(SPOT_WHITE, 100));
        CHECK(g.placeBet(SPOT_BLUE_FISH, 100));
        CHECK(g.totalBet() == 200);
        CHECK(g.balance() == 9800);
        SpinResult r = g.spinAt(segWhite);
        CHECK(r.won == 200);            // only the white bet pays
        CHECK(g.balance() == 10000);
    }

    // ---- 5. bet validation ----------------------------------------------
    {
        Game g(7);
        CHECK(!g.placeBet(SPOT_WHITE, 10001));   // more than balance
        CHECK(g.balance() == 10000);
        CHECK(!g.placeBet(SPOT_WHITE, 0));
        CHECK(!g.placeBet(SPOT_WHITE, -50));
        CHECK(!g.placeBet(99, 10));              // bad spot
        CHECK(g.placeBet(SPOT_WHITE, 10000));    // exactly the balance is fine
        CHECK(g.balance() == 0);
        CHECK(!g.placeBet(SPOT_WHITE, 1));       // nothing left
    }

    // ---- 6. undo ---------------------------------------------------------
    {
        Game g(7);
        CHECK(!g.undo());                        // nothing to undo
        CHECK(!g.canUndo());
        g.placeBet(SPOT_WHITE, 100);
        CHECK(g.canUndo());
        CHECK(g.undo());
        CHECK(g.balance() == 10000);
        CHECK(g.betAt(SPOT_WHITE) == 0);
        CHECK(!g.undo());                        // stack is empty again
    }
    {
        Game g(7);
        g.placeBet(SPOT_WHITE, 100);
        g.placeBet(SPOT_BLUE_FISH, 200);
        CHECK(g.undo());
        CHECK(g.betAt(SPOT_BLUE_FISH) == 0);
        CHECK(g.betAt(SPOT_WHITE) == 100);
        CHECK(g.balance() == 9900);
    }

    // ---- 7. undo of DOUBLE ----------------------------------------------
    {
        Game g(7);
        CHECK(!g.doubleBets());                  // nothing bet yet
        g.placeBet(SPOT_WHITE, 100);
        CHECK(g.doubleBets());
        CHECK(g.betAt(SPOT_WHITE) == 200);
        CHECK(g.balance() == 9800);
        CHECK(g.undo());                         // one action undoes the whole double
        CHECK(g.betAt(SPOT_WHITE) == 100);
        CHECK(g.balance() == 9900);
    }

    // ---- 8. undo of ALL BONUSES -----------------------------------------
    {
        Game g(7);
        CHECK(g.allBonuses(300));
        CHECK(g.betAt(SPOT_BLUE_FISH) == 100);
        CHECK(g.betAt(SPOT_ORANGE_FISH) == 100);
        CHECK(g.betAt(SPOT_RED_FISH) == 100);
        CHECK(g.balance() == 9700);
        CHECK(g.undo());
        CHECK(g.betAt(SPOT_BLUE_FISH) == 0);
        CHECK(g.betAt(SPOT_ORANGE_FISH) == 0);
        CHECK(g.betAt(SPOT_RED_FISH) == 0);
        CHECK(g.balance() == 10000);
    }

    // ---- 9. ALL BONUSES split -------------------------------------------
    {
        Game g(7);
        CHECK(g.allBonuses(300));
        CHECK(g.betAt(SPOT_BLUE_FISH) == 100);
        CHECK(g.betAt(SPOT_ORANGE_FISH) == 100);
        CHECK(g.betAt(SPOT_RED_FISH) == 100);
    }
    {
        Game g(7);
        CHECK(g.allBonuses(10));                 // 10 -> 4 / 3 / 3
        CHECK(g.betAt(SPOT_BLUE_FISH) == 4);
        CHECK(g.betAt(SPOT_ORANGE_FISH) == 3);
        CHECK(g.betAt(SPOT_RED_FISH) == 3);
        CHECK(g.totalBet() == 10);
    }
    {
        Game g(7);
        CHECK(!g.allBonuses(20000));             // more than balance
        CHECK(g.totalBet() == 0);
    }

    // ---- 10. DOUBLE rejected when the balance is too low ---------------
    {
        Game g(7);
        g.placeBet(SPOT_WHITE, 5000);
        g.placeBet(SPOT_BLUE_FISH, 5000);
        CHECK(g.balance() == 0);
        CHECK(g.totalBet() == 10000);
        CHECK(!g.canDouble());
        CHECK(!g.doubleBets());
        CHECK(g.betAt(SPOT_WHITE) == 5000);      // bets untouched
        CHECK(g.betAt(SPOT_BLUE_FISH) == 5000);
    }

    // ---- 11. refill rules ------------------------------------------------
    {
        Game g(7);
        CHECK(!g.canRefill());                   // 10000 is not below 100
        CHECK(!g.refill());
        CHECK(g.balance() == 10000);
        g.setBalanceForTest(100);                // boundary: 100 is not below 100
        CHECK(!g.canRefill());
        CHECK(!g.refill());
        g.setBalanceForTest(99);
        CHECK(g.canRefill());
        CHECK(g.refill());
        CHECK(g.balance() == 10099);
    }

    // ---- 12. multiplier badge multiplies the fish payout ----------------
    {
        Game g(7);
        g.forceBadge(segBlue, 3);
        g.placeBet(SPOT_BLUE_FISH, 100);
        SpinResult r = g.spinAt(segBlue);
        CHECK(r.won == 1500);                    // 5x * 3
        CHECK(r.badgeMultiplier == 3);
    }
    {
        Game g(7);
        g.forceBadge(segOrange, 10);
        g.placeBet(SPOT_ORANGE_FISH, 100);
        SpinResult r = g.spinAt(segOrange);
        CHECK(r.won == 15000);                   // 15x * 10
    }
    {
        // badge on a different blue segment must NOT multiply
        int otherBlue = -1;
        const int* L = wheelLayout();
        for (int i = 0; i < WHEEL_SEGMENTS; ++i) {
            if (L[i] == SEG_BLUE_FISH && i != segBlue) otherBlue = i;
        }
        Game g(7);
        g.forceBadge(otherBlue, 5);
        g.placeBet(SPOT_BLUE_FISH, 100);
        SpinResult r = g.spinAt(segBlue);
        CHECK(r.won == 500);                     // plain 5x
        CHECK(r.badgeMultiplier == 1);
    }

    // ---- 13. 2,000 simulated spins --------------------------------------
    {
        Game g(12345);
        bool ok = true;
        bool badgeRule = true;
        bool badgeRange = true;
        bool histOk = true;
        int badgesSeen = 0;
        const int* L = wheelLayout();

        for (int i = 0; i < 2000; ++i) {
            // badge rule: fish segment only, 2..10
            int bs = g.badgeSegment();
            int bm = g.badgeMultiplier();
            if (bs >= 0) {
                ++badgesSeen;
                if (L[bs] < SEG_BLUE_FISH) badgeRule = false;
                if (bm < 2 || bm > 10) badgeRange = false;
            }

            // place a few random bets, then spin
            long long bal = g.balance();
            if (bal < 100) g.refill();
            int spot = (int)(i % 5);
            long long amount = 10 + (i % 7) * 10;
            if (amount <= g.balance()) g.placeBet(spot, amount);
            if (i % 4 == 0 && g.canDouble()) g.doubleBets();
            if (i % 9 == 0 && g.balance() >= 100) g.allBonuses(100);

            SpinResult r = g.spin();
            if (r.segment < 0 || r.segment >= WHEEL_SEGMENTS) ok = false;
            if (g.balance() < 0) ok = false;
            if (g.totalBet() != 0) ok = false;
            if (g.history().size() > (size_t)HISTORY_LEN) histOk = false;
        }
        CHECK(ok);            // 2000 spins settled, balance never negative
        CHECK(badgeRule);     // badge only ever on a fish segment
        CHECK(badgeRange);    // badge multiplier always 2..10
        CHECK(histOk);        // history never longer than 14
        CHECK(badgesSeen > 500 && badgesSeen < 900);  // about 35% of 2000
    }

    // ---- 14. history -----------------------------------------------------
    {
        Game g(99);
        for (int i = 0; i < 20; ++i) g.spin();
        CHECK(g.history().size() == 14);
        SpinResult last = g.spin();
        CHECK(g.history()[0] == last.segment);   // newest first
        bool inRange = true;
        for (int v : g.history()) {
            if (v < 0 || v >= WHEEL_SEGMENTS) inRange = false;
        }
        CHECK(inRange);
    }

    // ---- 15. save / load -------------------------------------------------
    {
        Game g(4242);
        g.placeBet(SPOT_WHITE, 150);
        g.placeBet(SPOT_RED_FISH, 50);
        g.spin();
        g.placeBet(SPOT_BLUE_FISH, 200);
        g.placeBet(SPOT_ORANGE_FISH, 30);
        std::string s = g.save();

        Game h(1);
        CHECK(h.load(s));
        CHECK(h.balance() == g.balance());
        CHECK(h.betAt(SPOT_BLUE_FISH) == g.betAt(SPOT_BLUE_FISH));
        CHECK(h.betAt(SPOT_ORANGE_FISH) == g.betAt(SPOT_ORANGE_FISH));
        CHECK(h.betAt(SPOT_WHITE) == g.betAt(SPOT_WHITE));
        CHECK(h.badgeSegment() == g.badgeSegment());
        CHECK(h.badgeMultiplier() == g.badgeMultiplier());
        CHECK(h.history() == g.history());
        CHECK(h.totalBet() == g.totalBet());
        // in-round bets survived: spinning from the loaded state settles them
        SpinResult r = h.spin();
        CHECK(r.totalBet == g.totalBet());
        CHECK(h.totalBet() == 0);
        CHECK(!h.load("garbage"));
        CHECK(!h.load("v1\nbal -5\n"));
    }

    std::printf("PASS %d/%d\n", g_pass, g_total);
    return g_pass == g_total ? 0 : 1;
}
