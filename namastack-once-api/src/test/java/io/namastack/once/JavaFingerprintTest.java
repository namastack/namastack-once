package io.namastack.once;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

class JavaFingerprintTest {
  @Test
  void usesProviderVersionAndMapsFingerprintMismatch() {
    IdempotencyFingerprintProvider<String> provider = String::trim;
    var request = IdempotencyRequest.of("order", "key").withFingerprint(" a ", provider);

    assertThat(request.fingerprint()).isEqualTo(new RequestFingerprint("a", 1));
    assertThat(request.withFingerprint("a")).isEqualTo(request);
    var context = new IdempotencyDuplicateContext(request.scope(), request.key(), "hash");
    IdempotencyResult<String> result = new IdempotencyResult.Mismatch<>(context);
    assertThat(result.wasExecuted()).isFalse();
    String outcome = result.fold(value -> value, duplicate -> "duplicate", mismatch -> "mismatch");
    assertThat(outcome).isEqualTo("mismatch");
  }

  @Test
  void passesNullSubjectsToTheProvider() {
    IdempotencyFingerprintProvider<String> provider = subject -> subject == null ? "none" : subject;
    var fingerprint = IdempotencyRequest.of("order", "key").withFingerprint(null, provider).fingerprint();

    assertThat(fingerprint).isEqualTo(new RequestFingerprint("none", 1));
  }

  @Test
  void rejectsNullFromTheProvider() {
    IdempotencyFingerprintProvider<String> provider = subject -> null;

    assertThatIllegalArgumentException()
        .isThrownBy(() -> IdempotencyRequest.of("order", "key").withFingerprint("a", provider))
        .withMessageContaining("must not return null");
  }
}
