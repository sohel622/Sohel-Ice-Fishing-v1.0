// Sohel Ice Fishing - game core (C++17)
#include "ice_core.h"

#include <cstdio>
#include <sstream>

namespace ice {

const int PAYOUT_MULT[SPOT_COUNT] = {2, 2, 5, 15, 50};

namespace {

// Fish wedge positions on the 54-segment wheel: evenly spread, blue most
// common, orange in between, exactly one red.
const int kRedPos = 0;
const int kOrangePos[3] = {9, 27, 45};
const int kBluePos[6] = {4, 13, 22, 31, 40, 49};

void buildLayout(int* layout) {
    for (int i = 0; i < WHEEL_SEGMENTS; ++i) layout[i] = SEG_WHITE;
    layout[kRedPos] = SEG_RED_FISH;
    for (int i = 0; i < 3; ++i) layout[kOrangePos[i]] = SEG_ORANGE_FISH;
    for (int i = 0; i < 6; ++i) layout[kBluePos[i]] = SEG_BLUE_FISH;

    // Alternate white / light blue on the 44 plain segments.
    int k = 0;
    for (int i = 0; i < WHEEL_SEGMENTS; ++i) {
        if (layout[i] == SEG_WHITE) {
            layout[i] = (k % 2 == 0) ? SEG_WHITE : SEG_LIGHT_BLUE;
            ++k;
        }
    }
}

}  // namespace

const int* wheelLayout() {
    static int layout[WHEEL_SEGMENTS];
    static bool built = false;
    if (!built) {
        buildLayout(layout);
        built = true;
    }
    return layout;
}

Game::Game(uint32_t seed)
    : balance_(START_BALANCE), badgeSeg_(-1), badgeMul_(1), seed_(seed), counter_(0) {
    for (int i = 0; i < SPOT_COUNT; ++i) bets_[i] = 0;
    newRound();
}

void Game::reset() {
    balance_ = START_BALANCE;
    for (int i = 0; i < SPOT_COUNT; ++i) bets_[i] = 0;
    history_.clear();
    undoStack_.clear();
    counter_ = 0;
    newRound();
}

// Cheap deterministic PRNG: a hash of (seed, call counter). State is just
// two integers, so save/load is exact.
uint32_t Game::nextRand() {
    uint32_t x = seed_ ^ (counter_ * 0x9E3779B9u + 0x85EBCA6Bu);
    ++counter_;
    x ^= x >> 16;
    x *= 0x7feb352du;
    x ^= x >> 15;
    x *= 0x846ca68bu;
    x ^= x >> 16;
    return x;
}

void Game::newRound() {
    badgeSeg_ = -1;
    badgeMul_ = 1;
    if (nextRand() % 100u < 35u) {  // about 35% of rounds
        const int* L = wheelLayout();
        int fish[10];
        int n = 0;
        for (int i = 0; i < WHEEL_SEGMENTS; ++i) {
            if (L[i] >= SEG_BLUE_FISH) fish[n++] = i;
        }
        badgeSeg_ = fish[nextRand() % (uint32_t)n];
        badgeMul_ = 2 + (int)(nextRand() % 9u);  // 2 .. 10
    }
}

void Game::forceBadge(int segment, int multiplier) {
    badgeSeg_ = segment;
    badgeMul_ = multiplier;
}

long long Game::betAt(int spot) const {
    if (spot < 0 || spot >= SPOT_COUNT) return 0;
    return bets_[spot];
}

long long Game::totalBet() const {
    long long t = 0;
    for (int i = 0; i < SPOT_COUNT; ++i) t += bets_[i];
    return t;
}

void Game::pushUndo() {
    Snap s;
    s.bal = balance_;
    for (int i = 0; i < SPOT_COUNT; ++i) s.b[i] = bets_[i];
    undoStack_.push_back(s);
    if (undoStack_.size() > 64) undoStack_.erase(undoStack_.begin());
}

bool Game::placeBet(int spot, long long amount) {
    if (spot < 0 || spot >= SPOT_COUNT) return false;
    if (amount <= 0) return false;
    if (amount > balance_) return false;   // balance can never go negative
    pushUndo();
    balance_ -= amount;
    bets_[spot] += amount;
    return true;
}

bool Game::undo() {
    if (undoStack_.empty()) return false;
    Snap s = undoStack_.back();
    undoStack_.pop_back();
    balance_ = s.bal;
    for (int i = 0; i < SPOT_COUNT; ++i) bets_[i] = s.b[i];
    return true;
}

bool Game::canDouble() const {
    long long t = totalBet();
    return t > 0 && t <= balance_;
}

bool Game::doubleBets() {
    if (!canDouble()) return false;
    long long t = totalBet();
    pushUndo();
    balance_ -= t;
    for (int i = 0; i < SPOT_COUNT; ++i) bets_[i] *= 2;
    return true;
}

bool Game::allBonuses(long long chip) {
    if (chip <= 0 || chip > balance_) return false;
    long long each = chip / 3;
    long long rem = chip - each * 3;   // remainder goes to the blue fish
    pushUndo();
    balance_ -= chip;
    bets_[SPOT_BLUE_FISH] += each + rem;
    bets_[SPOT_ORANGE_FISH] += each;
    bets_[SPOT_RED_FISH] += each;
    return true;
}

bool Game::refill() {
    if (!canRefill()) return false;
    balance_ += REFILL_AMOUNT;
    undoStack_.clear();   // a refill is not undoable
    return true;
}

bool Game::addBonusWin(long long amount) {
    if (amount <= 0) return false;
    balance_ += amount;
    return true;
}

SpinResult Game::spin() {
    int seg = (int)(nextRand() % (uint32_t)WHEEL_SEGMENTS);
    return resolve(seg);
}

SpinResult Game::spinAt(int segment) {
    if (segment < 0) segment = 0;
    if (segment >= WHEEL_SEGMENTS) segment = WHEEL_SEGMENTS - 1;
    return resolve(segment);
}

SpinResult Game::resolve(int segment) {
    const int* L = wheelLayout();
    SpinResult r;
    r.segment = segment;
    r.type = L[segment];
    r.totalBet = totalBet();

    int badgeMul = 1;
    if (segment == badgeSeg_ && badgeMul_ > 1) badgeMul = badgeMul_;
    r.badgeMultiplier = badgeMul;

    for (int s = 0; s < SPOT_COUNT; ++s) {
        if (bets_[s] <= 0) continue;
        if (s != r.type) continue;   // losing bets are simply gone
        long long mult = PAYOUT_MULT[s];
        if (badgeMul > 1) mult *= badgeMul;   // badge sits on a fish segment only
        r.won += bets_[s] * mult;
    }
    r.net = r.won - r.totalBet;

    balance_ += r.won;

    history_.insert(history_.begin(), segment);
    if ((int)history_.size() > HISTORY_LEN) history_.resize(HISTORY_LEN);

    for (int i = 0; i < SPOT_COUNT; ++i) bets_[i] = 0;
    undoStack_.clear();
    newRound();
    return r;
}

std::string Game::save() const {
    std::ostringstream o;
    o << "v1\n";
    o << "bal " << balance_ << "\n";
    o << "bets";
    for (int i = 0; i < SPOT_COUNT; ++i) o << ' ' << bets_[i];
    o << "\n";
    o << "badge " << badgeSeg_ << ' ' << badgeMul_ << "\n";
    o << "rng " << seed_ << ' ' << counter_ << "\n";
    o << "hist";
    for (size_t i = 0; i < history_.size(); ++i) o << ' ' << history_[i];
    o << "\n";
    return o.str();
}

bool Game::load(const std::string& text) {
    std::istringstream in(text);
    std::string line;

    long long bal = -1;
    long long b[SPOT_COUNT] = {0, 0, 0, 0, 0};
    int bseg = -1, bmul = 1;
    uint32_t seed = seed_, counter = 0;
    std::vector<int> hist;
    bool haveBal = false;

    while (std::getline(in, line)) {
        std::istringstream ls(line);
        std::string key;
        if (!(ls >> key)) continue;
        if (key == "bal") {
            if (ls >> bal) haveBal = true;
        } else if (key == "bets") {
            for (int i = 0; i < SPOT_COUNT; ++i) {
                if (!(ls >> b[i])) b[i] = 0;
            }
        } else if (key == "badge") {
            ls >> bseg >> bmul;
        } else if (key == "rng") {
            ls >> seed >> counter;
        } else if (key == "hist") {
            int v;
            while (ls >> v) {
                if (v >= 0 && v < WHEEL_SEGMENTS) hist.push_back(v);
            }
        }
    }

    if (!haveBal || bal < 0) return false;
    for (int i = 0; i < SPOT_COUNT; ++i) {
        if (b[i] < 0) return false;
    }
    if (bseg < 0 || bseg >= WHEEL_SEGMENTS) {
        bseg = -1;
        bmul = 1;
    }
    if (bmul < 2 || bmul > 10) bmul = 1;
    if (hist.size() > (size_t)HISTORY_LEN) hist.resize(HISTORY_LEN);

    balance_ = bal;
    for (int i = 0; i < SPOT_COUNT; ++i) bets_[i] = b[i];
    badgeSeg_ = bseg;
    badgeMul_ = bmul;
    seed_ = seed;
    counter_ = counter;
    history_ = hist;
    undoStack_.clear();
    return true;
}

}  // namespace ice
