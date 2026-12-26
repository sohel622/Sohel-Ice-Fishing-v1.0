// Sohel Ice Fishing - game core (C++17)
// Free coins only. No real money, no network, no permissions.
#pragma once

#include <cstdint>
#include <string>
#include <vector>

namespace ice {

const int WHEEL_SEGMENTS = 54;
const int HISTORY_LEN = 14;
const int SPOT_COUNT = 5;

// Segment types. The numbering is shared with the bet spots on purpose:
// betting spot N wins when the wheel stops on a segment of type N.
enum SegType {
    SEG_WHITE = 0,
    SEG_LIGHT_BLUE = 1,
    SEG_BLUE_FISH = 2,
    SEG_ORANGE_FISH = 3,
    SEG_RED_FISH = 4
};

enum BetSpot {
    SPOT_WHITE = 0,
    SPOT_LIGHT_BLUE = 1,
    SPOT_BLUE_FISH = 2,
    SPOT_ORANGE_FISH = 3,
    SPOT_RED_FISH = 4
};

// TOTAL multiplier returned for a winning bet (stake included).
extern const int PAYOUT_MULT[SPOT_COUNT];  // {2, 2, 5, 15, 50}

const long long START_BALANCE = 10000;
const long long REFILL_AMOUNT = 10000;
const long long REFILL_BELOW = 100;  // refill allowed only when balance < 100

struct SpinResult {
    int segment = 0;
    int type = 0;
    long long totalBet = 0;
    long long won = 0;   // coins returned (0 when nothing won)
    long long net = 0;   // won - totalBet
    int badgeMultiplier = 1;
};

// The 54-segment wheel layout (22 white, 22 light blue, 6 blue fish,
// 3 orange fish, 1 red fish). Same array for the life of the process.
const int* wheelLayout();

class Game {
public:
    explicit Game(uint32_t seed = 1);
    void reset();

    // --- betting -------------------------------------------------------
    bool placeBet(int spot, long long amount);   // false: invalid / not enough coins
    bool undo();                                 // undo last bet / double / all-bonuses
    bool canDouble() const;
    bool doubleBets();                           // doubles every current bet
    bool allBonuses(long long chip);             // split chip over the 3 fish

    // --- refill --------------------------------------------------------
    bool canRefill() const { return balance_ < REFILL_BELOW; }
    bool refill();                               // +REFILL_AMOUNT when balance < 100
    bool addBonusWin(long long amount);           // bonus game payout

    // --- state ---------------------------------------------------------
    long long balance() const { return balance_; }
    long long betAt(int spot) const;
    long long totalBet() const;
    int badgeSegment() const { return badgeSeg_; }      // -1 when no badge this round
    int badgeMultiplier() const { return badgeMul_; }   // 1 when no badge
    const std::vector<int>& history() const { return history_; }
    bool canUndo() const { return !undoStack_.empty(); }

    // --- round ---------------------------------------------------------
    SpinResult spin();                 // random segment, settles the round
    SpinResult spinAt(int segment);    // settle a given segment (tests / replay)

    // --- persistence ---------------------------------------------------
    std::string save() const;
    bool load(const std::string& text);

    // --- test helpers --------------------------------------------------
    void setSeed(uint32_t seed) { seed_ = seed; }
    void forceBadge(int segment, int multiplier);
    void setBalanceForTest(long long v) { balance_ = v; }

private:
    struct Snap {
        long long bal;
        long long b[SPOT_COUNT];
    };

    long long balance_;
    long long bets_[SPOT_COUNT];
    int badgeSeg_;
    int badgeMul_;
    std::vector<int> history_;
    std::vector<Snap> undoStack_;
    uint32_t seed_;
    uint32_t counter_;

    uint32_t nextRand();
    void newRound();
    void pushUndo();
    SpinResult resolve(int segment);
};

}  // namespace ice
