 /**
 * Copyright 2019-2026, Tomasz Żebrowski
 *
 * <p>Licensed to the Apache Software Foundation (ASF) under one or more contributor license
 * agreements. See the NOTICE file distributed with this work for additional information regarding
 * copyright ownership. The ASF licenses this file to You under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance with the License. You may obtain a
 * copy of the License at
 *
 * <p>http://www.apache.org/licenses/LICENSE-2.0
 *
 * <p>Unless required by applicable law or agreed to in writing, software distributed under the
 * License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either
 * express or implied. See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.obd.metrics.transport.message;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

public class ConnectorResponseFactoryTest {

	private static final int BUFFER_SIZE = 384;

	/** The receive loop skips a 12-character "SEARCHING..." prefix by wrapping from offset 12. */
	@Test
	public void wrapFromOffsetCopiesOnlyTheAnswer() {
		final byte[] buffer = new byte[BUFFER_SIZE];
		final String prefix = "SEARCHING...";
		final char[] answer = new char[BUFFER_SIZE - prefix.length()];
		Arrays.fill(answer, 'A');
		final byte[] read = (prefix + new String(answer)).getBytes(StandardCharsets.ISO_8859_1);
		System.arraycopy(read, 0, buffer, 0, read.length);

		final ConnectorResponse response = new ConnectorResponseFactory(1, BUFFER_SIZE).wrap(buffer, prefix.length(),
				read.length);

		Assertions.assertThat(response.getMessage()).isEqualTo(new String(answer));
	}

	@Test
	public void wrapFromStartCopiesTheWholeAnswer() {
		final byte[] buffer = new byte[BUFFER_SIZE];
		final byte[] read = "410C1AF8".getBytes(StandardCharsets.ISO_8859_1);
		System.arraycopy(read, 0, buffer, 0, read.length);

		final ConnectorResponse response = new ConnectorResponseFactory(1, BUFFER_SIZE).wrap(buffer, 0, read.length);

		Assertions.assertThat(response.getMessage()).isEqualTo("410C1AF8");
	}
}
