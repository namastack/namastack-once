package io.namastack.once;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

class JavaFingerprintTest {
  @Test
  void usesProviderVersionAndMapsFingerprintMismatch() {
    IdempotencyFingerprintProvider<String> provider = String::trim;
    var request = IdempotencyRequest.of("order", "key").withFingerprint(" a ", provider);

    assertThat(request.fingerprint().parts()).containsExactly(new RequestFingerprint.Part("a", 1));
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
    var fingerprint = RequestFingerprint.builder().add(null, provider).build();

    assertThat(fingerprint.parts()).containsExactly(new RequestFingerprint.Part("none", 1));
  }

  @Test
  void rejectsNullFromTheProvider() {
    IdempotencyFingerprintProvider<String> provider = subject -> null;

    assertThatIllegalArgumentException()
        .isThrownBy(() -> RequestFingerprint.builder().add("a", provider))
        .withMessageContaining("must not return null");
  }

  @Test
  void combinesSeveralParts() {
    IdempotencyFingerprintProvider<Object> provider = Object::toString;
    var fingerprint = RequestFingerprint.builder().add("a").add("b", 2).add(42, provider).build();
    var request = IdempotencyRequest.of("order", "key").withFingerprint(fingerprint);

    assertThat(request.fingerprint().parts()).containsExactly(
        new RequestFingerprint.Part("a", 1),
        new RequestFingerprint.Part("b", 2),
        new RequestFingerprint.Part("42", 1));
  }
}
