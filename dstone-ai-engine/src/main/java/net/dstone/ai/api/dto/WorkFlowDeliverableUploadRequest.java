package net.dstone.ai.api.dto;

import java.util.List;

/**
 * <pre>
 * 사람이 로컬에서 고친 파일을 결과 폴더로 올리는 요청입니다(POST .../deliverable/files).
 * </pre>
 *
 * @param files 올릴 파일들
 */
public record WorkFlowDeliverableUploadRequest(List<Item> files) {

	/**
	 * @param path    원본 루트 기준 상대경로(결과 목록이나 watch에 있는 것)
	 * @param content 올릴 내용(base64)
	 * @param hash    화면이 비교할 때 본 결과 파일의 해시(WorkFlowDeliverable.Item.hash). 결과에 없던 파일이면 null
	 */
	public record Item(String path, String content, String hash) {
	}
}
