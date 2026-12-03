package io.namastack.once;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class JavaFingerprintTest {
  @Test
  void usesProviderVersionAndMapsFingerprintMismatch() {
    IdempotencyFingerprintProvider<String> provider = String::trim;
    var request = IdempotencyRequest.of("order", "key")
        .withFingerprint(provider.fingerprint(" a "), provider.version());

    assertThat(request.fingerprint()).isEqualTo(new RequestFingerprint("a", 1));
    var context = new IdempotencyDuplicateContext(request.scope(), request.key(), "hash");
    IdempotencyResult<String> result = new IdempotencyResult.Mismatch<>(context);
    assertThat(result.wasExecuted()).isFalse();
    String outcome = result.fold(value -> value, duplicate -> "duplicate", mismatch -> "mismatch");
    assertThat(outcome).isEqualTo("mismatch");
  }
}
