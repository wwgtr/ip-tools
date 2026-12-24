package com.wwgtr.iptools.core;

/** Where a tool writes its results. */
public interface Out {
    void line(String text);
    boolean cancelled();
    /** A latency sample for the ping graph. */
    default void sample(float ms) {}
}
