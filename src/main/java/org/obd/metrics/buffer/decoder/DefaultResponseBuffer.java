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
package org.obd.metrics.buffer.decoder;

import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.TimeUnit;

import lombok.extern.slf4j.Slf4j;

@Slf4j
final class DefaultConnectorResponseBuffer implements ConnectorResponseBuffer {
	private static final long POLL_TIMEOUT_MS = 100;

	private volatile LinkedBlockingDeque<ConnectorResponseWrapper> deque = new LinkedBlockingDeque<>();

	@Override
	public ConnectorResponseBuffer clear() {
		log.info("Invaldiating {} commands in the queue.", deque.size());
		deque.clear();
		return this;
	}

	@Override
	public ConnectorResponseBuffer addLast(ConnectorResponseWrapper command) {
		try {
			deque.putLast(command);
		} catch (final InterruptedException e) {
			log.warn("Failed to add command to the queue", e);
		}
		return this;
	}

	@Override
	public ConnectorResponseWrapper get() throws InterruptedException {
		// Waits a bounded time, so a decoder stopped by onError (no reply will ever come) sees its stop flag
		// and finishes. A blocking take kept the workflow task from ending, and onStopped was never raised.
		return deque.pollFirst(POLL_TIMEOUT_MS, TimeUnit.MILLISECONDS);
	}
}
