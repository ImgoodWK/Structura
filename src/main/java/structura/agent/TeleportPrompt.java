package structura.agent;

import structura.agent.Plot.Pos;

/**
 * One local integrated-server invitation. Only immutable coordinates and a one-shot
 * decision cross the client/server thread boundary. No client classes or world access.
 */
final class TeleportPrompt {
    enum Decision { WAITING, ACCEPT, CANCEL, EXPIRED, CLOSED }

    final Pos a, b;
    final int dimension, x, z;
    final long expiresAt;
    private Decision decision = Decision.WAITING;

    TeleportPrompt(Pos a, Pos b, int dimension, long now) {
        this.a = a;
        this.b = b;
        this.dimension = dimension;
        this.x = (int)(((long)a.x + b.x) / 2);
        this.z = (int)(((long)a.z + b.z) / 2);
        this.expiresAt = now + 180_000L;
    }

    synchronized boolean waiting(long now) {
        return decision == Decision.WAITING && now < expiresAt;
    }

    synchronized void answer(boolean accept, long now) {
        if (waiting(now)) decision = accept ? Decision.ACCEPT : Decision.CANCEL;
    }

    // Server thread only. Recheck the deadline even if the client clicked before a long pause.
    synchronized Decision poll(long now) {
        if (decision == Decision.CLOSED) return Decision.CLOSED;
        if (now >= expiresAt && decision != Decision.CANCEL) decision = Decision.EXPIRED;
        Decision result = decision;
        if (result != Decision.WAITING) decision = Decision.CLOSED;
        return result;
    }

    synchronized void invalidate() {
        decision = Decision.CLOSED;
    }
}
