package io.systempulse.exception;

public final class UnsafeTestException extends IllegalStateException {
  public UnsafeTestException(String key) {
    super(key);
  }
}
