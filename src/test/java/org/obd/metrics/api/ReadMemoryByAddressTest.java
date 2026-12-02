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
package org.obd.metrics.api;

import java.io.IOException;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.obd.metrics.api.model.AdaptiveTimeoutPolicy;
import org.obd.metrics.api.model.Adjustments;
import org.obd.metrics.api.model.BatchPolicy;
import org.obd.metrics.api.model.CachePolicy;
import org.obd.metrics.api.model.ObdMetric;
import org.obd.metrics.api.model.ProducerPolicy;
import org.obd.metrics.api.model.Query;
import org.obd.metrics.pid.PidDefinition;
import org.obd.metrics.pid.ValueType;
import org.obd.metrics.test.DataCollector;
import org.obd.metrics.test.MockAdapterConnection;
import org.obd.metrics.test.SimpleWorkflowFactory;
import org.obd.metrics.test.WorkflowFinalizer;
import org.obd.metrics.test.WorkflowMonitor;

// UDS ReadMemoryByAddress (0x23): pid = addressAndLengthFormatIdentifier + address + size, answer 0x63 + data only.
// Single-frame answers only (up to 6 data bytes on CAN).
public class ReadMemoryByAddressTest {

	private static final long BYTE_ID = 20001L;
	private static final long WORD_ID = 20002L;
	private static final long LONG_ID = 20003L;
	private static final long WIDE_ID = 20004L;
	private static final long DID_ID = 20005L;

	@Test
	public void definitionTest() {
		final PidDefinition pid = byteRead();

		Assertions.assertThat(pid.isReadMemoryByAddress()).isTrue();
		Assertions.assertThat(pid.getQuery()).isEqualTo("23140010203001");
		Assertions.assertThat(pid.getSuccessCode()).isEqualTo("63");
		Assertions.assertThat(did().isReadMemoryByAddress()).isFalse();
		Assertions.assertThat(did().getSuccessCode()).isEqualTo("622000");
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	public void decodeTest(boolean batchEnabled) throws IOException, InterruptedException {
		final DataCollector collector = new DataCollector();
		final Workflow workflow = SimpleWorkflowFactory.getWorkflow(collector);
		workflow.getPidRegistry().register(byteRead());
		workflow.getPidRegistry().register(new PidDefinition(WORD_ID, 2, "(A * 256) + B", "23", "140010204002", "",
				"Word", 0, 65535, ValueType.INT));
		workflow.getPidRegistry().register(new PidDefinition(LONG_ID, 4, "(A * 16777216) + (B * 65536) + (C * 256) + D",
				"23", "140010205004", "", "Long", 0, 2147483647, ValueType.DOUBLE));
		workflow.getPidRegistry().register(new PidDefinition(WIDE_ID, 6, "F", "23", "140010205006", "", "Wide",
				0, 255, ValueType.INT));
		workflow.getPidRegistry().register(did());

		final MockAdapterConnection connection = MockAdapterConnection.builder()
				.requestResponse("23140010203001", "6302")
				.requestResponse("23140010204002", "6300FA")
				.requestResponse("23140010205004", "6301020304")
				.requestResponse("23140010205006", "630102030405AA")
				.requestResponse("222000", "6220000BEA")
				.requestResponse("22 2000", "6220000BEA")
				.build();

		final Query query = Query.builder().pid(BYTE_ID).pid(WORD_ID).pid(LONG_ID).pid(WIDE_ID).pid(DID_ID).build();
		workflow.start(connection, query, adjustments(batchEnabled));
		WorkflowMonitor.waitUntilRunning(workflow);
		// the formula engine warms up on the first values: stop once every PID has a value
		WorkflowFinalizer.finalizeAfter(workflow, 5000, () -> hasValues(collector, workflow, BYTE_ID, WORD_ID, LONG_ID,
				WIDE_ID, DID_ID));

		// every 0x23 read goes out on its own, as written
		Assertions.assertThat(connection.recordedQueries()).contains("23140010203001", "23140010204002",
				"23140010205004", "23140010205006");
		Assertions.assertThat(connection.recordedQueries()).noneMatch(q -> q.startsWith("23 "));

		Assertions.assertThat(valueOf(collector, workflow, BYTE_ID).intValue()).isEqualTo(2);
		Assertions.assertThat(valueOf(collector, workflow, WORD_ID).intValue()).isEqualTo(250);
		Assertions.assertThat(valueOf(collector, workflow, LONG_ID).doubleValue()).isEqualTo(16909060.0);
		Assertions.assertThat(valueOf(collector, workflow, WIDE_ID).intValue()).isEqualTo(0xAA);
		Assertions.assertThat(valueOf(collector, workflow, DID_ID).intValue()).isEqualTo(0x0BEA);
	}

	@Test
	public void negativeResponseTest() throws IOException, InterruptedException {
		final DataCollector collector = new DataCollector();
		final Workflow workflow = SimpleWorkflowFactory.getWorkflow(collector);
		workflow.getPidRegistry().register(byteRead());

		final MockAdapterConnection connection = MockAdapterConnection.builder()
				.requestResponse("23140010203001", "7F2331")
				.build();

		workflow.start(connection, Query.builder().pid(BYTE_ID).build(), adjustments(false));
		WorkflowMonitor.waitUntilRunning(workflow);
		WorkflowFinalizer.finalizeAfter(workflow, 500);

		final ObdMetric metric = collector.findSingleMetricBy(workflow.getPidRegistry().findBy(BYTE_ID));
		Assertions.assertThat(metric == null || metric.getValue() == null).isTrue();
	}

	private static boolean hasValues(DataCollector collector, Workflow workflow, long... ids) {
		for (final long id : ids) {
			final ObdMetric metric = collector.findSingleMetricBy(workflow.getPidRegistry().findBy(id));
			if (metric == null || metric.getValue() == null) {
				return false;
			}
		}
		return true;
	}

	private static Number valueOf(DataCollector collector, Workflow workflow, long id) {
		final ObdMetric metric = collector.findSingleMetricBy(workflow.getPidRegistry().findBy(id));
		Assertions.assertThat(metric).as("metric %d", id).isNotNull();
		Assertions.assertThat(metric.getValue()).as("value %d", id).isNotNull();
		return (Number) metric.getValue();
	}

	private static Adjustments adjustments(boolean batchEnabled) {
		return Adjustments.builder()
				.vehicleDtcReadingEnabled(false)
				.vehicleMetadataReadingEnabled(false)
				.vehicleCapabilitiesReadingEnabled(false)
				.cachePolicy(CachePolicy.builder().storeResultCacheOnDisk(false).resultCacheEnabled(false).build())
				.adaptiveTimeoutPolicy(AdaptiveTimeoutPolicy.builder().enabled(false).commandFrequency(6).build())
				.producerPolicy(ProducerPolicy.builder().priorityQueueEnabled(true).build())
				.batchPolicy(BatchPolicy.builder().calculateResponseFrames(false).enabled(batchEnabled).build())
				.build();
	}

	private static PidDefinition byteRead() {
		return new PidDefinition(BYTE_ID, 1, "A", "23", "140010203001", "", "Byte", 0, 255, ValueType.INT);
	}

	private static PidDefinition did() {
		return new PidDefinition(DID_ID, 2, "(A * 256) + B", "22", "2000", "", "DID", 0, 65535, ValueType.INT);
	}
}
