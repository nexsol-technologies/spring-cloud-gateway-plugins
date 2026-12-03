/*
 * Copyright 2025 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package ch.nexsol.gateway.ui.passivescan;

import java.util.Map;

import ch.nexsol.gateway.pentest.core.model.OwaspCategory;
import ch.nexsol.gateway.pentest.core.model.Severity;
import ch.nexsol.gateway.pentest.core.store.FindingStore;
import ch.nexsol.gateway.pentest.core.store.FindingSummary;

/**
 * The counts of the passive-scan findings as the console reads them: the
 * {@link FindingSummary} of the store, and where its findings come from.
 *
 * @param total the number of distinct findings retained
 * @param bySeverity the count of distinct findings per severity
 * @param byCategory the count of distinct findings per OWASP category
 * @param coverage how many instances the findings were read from, or that they could not
 * be read; {@code null} for a store holding the findings of this instance alone
 */
public record FindingSummaryView(long total, Map<Severity, Long> bySeverity, Map<OwaspCategory, Long> byCategory,
		String coverage) {

	static FindingSummaryView of(FindingStore store) {
		FindingSummary summary = store.summary();
		return new FindingSummaryView(summary.total(), summary.bySeverity(), summary.byCategory(), store.coverage());
	}

}
