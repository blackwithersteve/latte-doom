package com.blackwithersteve.lattedoom.engine;

// what an engine in a shared game says to the server; its own thread
public interface CoopLink {
    void record(byte[] record);

    // empty: asked between two levels
    void saved(byte[] game);

    void caughtUp();

    void hash(int tic, long hash);
}
