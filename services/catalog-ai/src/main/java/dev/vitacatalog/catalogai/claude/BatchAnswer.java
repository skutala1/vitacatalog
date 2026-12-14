package dev.vitacatalog.catalogai.claude;

/**
 * What became of one label of a batch.
 *
 * @param labelId the id that the label was submitted with
 * @param answer unchecked; null unless the status is {@code READ}
 */
public record BatchAnswer(String labelId, Status status, LabelAnswer answer) {

	public enum Status {

		READ, DECLINED, UNUSABLE_ANSWER, ERROR, EXPIRED, CANCELED

	}

}
