package io.systempulse.hardware;

/** Each provider has a dedicated worker and writes only its own frame. Never block JavaFX. */
public interface HardwareSensorProvider extends AutoCloseable {
  void sample(Frame frame) throws Exception;

  default void close() {
    /* stateless providers have no native handles */
  }
}
