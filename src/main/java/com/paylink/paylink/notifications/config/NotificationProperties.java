package com.paylink.paylink.notifications.config;

import com.paylink.paylink.notifications.entity.NotificationChannel;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * Configuration properties for notification channels, bounded retries, and mock provider behavior.
 */
@ConfigurationProperties(prefix = "paylink.notifications")
public class NotificationProperties {

	private List<NotificationChannel> defaultChannels = List.of(
			NotificationChannel.SMS,
			NotificationChannel.EMAIL,
			NotificationChannel.PUSH
	);
	private Retry retry = new Retry();
	private Mock mock = new Mock();

	public List<NotificationChannel> getDefaultChannels() {
		return defaultChannels;
	}

	public void setDefaultChannels(List<NotificationChannel> defaultChannels) {
		this.defaultChannels = defaultChannels == null || defaultChannels.isEmpty()
				? List.of(NotificationChannel.SMS, NotificationChannel.EMAIL, NotificationChannel.PUSH)
				: List.copyOf(defaultChannels);
	}

	public Retry getRetry() {
		return retry;
	}

	public void setRetry(Retry retry) {
		this.retry = retry != null ? retry : new Retry();
	}

	public Mock getMock() {
		return mock;
	}

	public void setMock(Mock mock) {
		this.mock = mock != null ? mock : new Mock();
	}

	public static class Retry {
		/**
		 * Maximum number of retry attempts AFTER the initial delivery attempt (FR-23: 3 retries -> 4 total attempts).
		 */
		private int maxRetries = 3;
		/**
		 * Optional explicit per-retry delays in seconds (e.g. [30, 60, 120]).
		 * When empty, exponential backoff from initialDelaySeconds * backoffMultiplier^retryIndex is used.
		 */
		private List<Long> delaysSeconds = List.of(30L, 60L, 120L);
		private long initialDelaySeconds = 30;
		private double backoffMultiplier = 2.0;
		private boolean schedulerEnabled = true;
		private long pollIntervalMs = 30000;
		private long initialPollDelayMs = 10000;

		public int getMaxRetries() {
			return maxRetries;
		}

		public void setMaxRetries(int maxRetries) {
			this.maxRetries = Math.max(0, maxRetries);
		}

		/**
		 * Total delivery attempts allowed (1 initial + maxRetries).
		 */
		public int getMaxAttempts() {
			return 1 + maxRetries;
		}

		/**
		 * Convenience setter keeping maxRetries in sync when tests set total maxAttempts directly.
		 */
		public void setMaxAttempts(int maxAttempts) {
			this.maxRetries = Math.max(0, maxAttempts - 1);
		}

		public List<Long> getDelaysSeconds() {
			return delaysSeconds;
		}

		public void setDelaysSeconds(List<Long> delaysSeconds) {
			this.delaysSeconds = delaysSeconds == null ? List.of() : List.copyOf(delaysSeconds);
		}

		public long getInitialDelaySeconds() {
			return initialDelaySeconds;
		}

		public void setInitialDelaySeconds(long initialDelaySeconds) {
			this.initialDelaySeconds = Math.max(1, initialDelaySeconds);
		}

		public double getBackoffMultiplier() {
			return backoffMultiplier;
		}

		public void setBackoffMultiplier(double backoffMultiplier) {
			this.backoffMultiplier = Math.max(1.0, backoffMultiplier);
		}

		public boolean isSchedulerEnabled() {
			return schedulerEnabled;
		}

		public void setSchedulerEnabled(boolean schedulerEnabled) {
			this.schedulerEnabled = schedulerEnabled;
		}

		public long getPollIntervalMs() {
			return pollIntervalMs;
		}

		public void setPollIntervalMs(long pollIntervalMs) {
			this.pollIntervalMs = Math.max(1000, pollIntervalMs);
		}

		public long getInitialPollDelayMs() {
			return initialPollDelayMs;
		}

		public void setInitialPollDelayMs(long initialPollDelayMs) {
			this.initialPollDelayMs = Math.max(0, initialPollDelayMs);
		}

		/**
		 * Computes delay in seconds before retry #{retryIndex + 1} (0-based).
		 */
		public long delaySecondsForRetry(int retryIndex) {
			if (delaysSeconds != null && !delaysSeconds.isEmpty()) {
				int idx = Math.min(Math.max(0, retryIndex), delaysSeconds.size() - 1);
				return Math.max(1L, delaysSeconds.get(idx));
			}
			return Math.max(1L, Math.round(initialDelaySeconds * Math.pow(backoffMultiplier, Math.max(0, retryIndex))));
		}
	}

	public static class Mock {
		/**
		 * Marker substring triggering deterministic transient failure (retryable).
		 */
		private String failureMarker = "fail.mock";
		/**
		 * Marker substring triggering permanent validation/recipient failure (non-retryable -> immediate UNDELIVERED).
		 */
		private String permanentFailureMarker = "invalid.mock";

		public String getFailureMarker() {
			return failureMarker;
		}

		public void setFailureMarker(String failureMarker) {
			this.failureMarker = failureMarker;
		}

		public String getPermanentFailureMarker() {
			return permanentFailureMarker;
		}

		public void setPermanentFailureMarker(String permanentFailureMarker) {
			this.permanentFailureMarker = permanentFailureMarker;
		}
	}
}
