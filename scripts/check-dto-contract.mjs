import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');

const pairs = [
  ['backend/src/main/java/com/newsrater/dto/ReadingDto.java', 'ReadingDto', 'Reading'],
  ['backend/src/main/java/com/newsrater/dto/EditorialNoteDto.java', 'EditorialNoteDto', 'EditorialNote'],
  ['backend/src/main/java/com/newsrater/dto/StoryDto.java', 'StoryDto', 'Story'],
  ['backend/src/main/java/com/newsrater/dto/StorySummaryDto.java', 'StorySummaryDto', 'StorySummary'],
  ['backend/src/main/java/com/newsrater/dto/StorySearchHitDto.java', 'StorySearchHitDto', 'StorySearchHit'],
  ['backend/src/main/java/com/newsrater/dto/SideHeadlineDto.java', 'SideHeadlineDto', 'SideHeadline'],
  ['backend/src/main/java/com/newsrater/dto/CoveragePointDto.java', 'CoveragePointDto', 'CoveragePoint'],
  ['backend/src/main/java/com/newsrater/dto/RatedSourceDto.java', 'RatedSourceDto', 'RatedSource'],
  ['backend/src/main/java/com/newsrater/dto/ArticleDto.java', 'ArticleDto', 'Article'],
  ['backend/src/main/java/com/newsrater/dto/BiasDistributionDto.java', 'BiasDistributionDto', 'BiasDistribution'],
  ['backend/src/main/java/com/newsrater/dto/StoryIdsRequest.java', 'StoryIdsRequest', 'StoryIdsRequest'],
  ['backend/src/main/java/com/newsrater/dto/CreateStoryRequest.java', 'CreateStoryRequest', 'CreateStoryRequest'],
  ['backend/src/main/java/com/newsrater/dto/FeedItemDto.java', 'FeedItemDto', 'FeedItem'],
  ['backend/src/main/java/com/newsrater/dto/ClusterReviewDto.java', 'ClusterReviewDto', 'ClusterReview'],
  ['backend/src/main/java/com/newsrater/dto/ClusterWatchDto.java', 'ClusterWatchDto', 'ClusterWatch'],
  ['backend/src/main/java/com/newsrater/dto/ClusterWatchDecisionDto.java', 'ClusterWatchDecisionDto', 'ClusterWatchDecision'],
  ['backend/src/main/java/com/newsrater/dto/ClusterWatchRunDto.java', 'ClusterWatchRunDto', 'ClusterWatchRun'],
  ['backend/src/main/java/com/newsrater/dto/AccountDto.java', 'AccountDto', 'Account'],
  ['backend/src/main/java/com/newsrater/dto/OfficeRosterDto.java', 'OfficeRosterDto', 'OfficeRoster'],
  ['backend/src/main/java/com/newsrater/dto/OfficeHolderDto.java', 'OfficeHolderDto', 'OfficeHolder'],
  ['backend/src/main/java/com/newsrater/dto/OfficeChamberDto.java', 'OfficeChamberDto', 'OfficeChamber'],
  ['backend/src/main/java/com/newsrater/dto/OfficePartyCountDto.java', 'OfficePartyCountDto', 'OfficePartyCount'],
  ['backend/src/main/java/com/newsrater/dto/ManagementAccessDto.java', 'ManagementAccessDto', 'ManagementAccess'],
  ['backend/src/main/java/com/newsrater/dto/ManagementKpiDto.java', 'ManagementKpiDto', 'ManagementKpi'],
  ['backend/src/main/java/com/newsrater/dto/ManagementStageDto.java', 'ManagementStageDto', 'ManagementStage'],
  ['backend/src/main/java/com/newsrater/dto/ManagementLeanSliceDto.java', 'ManagementLeanSliceDto', 'ManagementLeanSlice'],
  ['backend/src/main/java/com/newsrater/dto/ManagementShownStoryDto.java', 'ManagementShownStoryDto', 'ManagementShownStory'],
  ['backend/src/main/java/com/newsrater/dto/ManagementClusteringDto.java', 'ManagementClusteringDto', 'ManagementClustering'],
  ['backend/src/main/java/com/newsrater/dto/ManagementBriefDto.java', 'ManagementBriefDto', 'ManagementBrief'],
  ['backend/src/main/java/com/newsrater/dto/ManagementOverviewDto.java', 'ManagementOverviewDto', 'ManagementOverview'],
  ['backend/src/main/java/com/newsrater/dto/ManagementClusterDto.java', 'ManagementClusterDto', 'ManagementCluster'],
  ['backend/src/main/java/com/newsrater/dto/ManagementMemberDto.java', 'ManagementMemberDto', 'ManagementMember'],
  ['backend/src/main/java/com/newsrater/dto/ManagementClusterDetailDto.java', 'ManagementClusterDetailDto', 'ManagementClusterDetail'],
  ['backend/src/main/java/com/newsrater/dto/ManagementCandidateDto.java', 'ManagementCandidateDto', 'ManagementCandidate'],
  ['backend/src/main/java/com/newsrater/dto/ManagementArticleDto.java', 'ManagementArticleDto', 'ManagementArticle'],
  ['backend/src/main/java/com/newsrater/dto/ManagementBiasDto.java', 'ManagementBiasDto', 'ManagementBias'],
  ['backend/src/main/java/com/newsrater/dto/ManagementSourceDto.java', 'ManagementSourceDto', 'ManagementSource'],
  ['backend/src/main/java/com/newsrater/dto/ManagementQueueItemDto.java', 'ManagementQueueItemDto', 'ManagementQueueItem'],
  ['backend/src/main/java/com/newsrater/dto/ManagementQueueDto.java', 'ManagementQueueDto', 'ManagementQueue'],
  ['backend/src/main/java/com/newsrater/dto/ManagementActivityDto.java', 'ManagementActivityDto', 'ManagementActivity'],
  ['backend/src/main/java/com/newsrater/dto/ManagementActivityPageDto.java', 'ManagementActivityPageDto', 'ManagementActivityPage'],
  ['backend/src/main/java/com/newsrater/dto/ManagementSeriesPointDto.java', 'ManagementSeriesPointDto', 'ManagementSeriesPoint'],
  ['backend/src/main/java/com/newsrater/dto/ManagementSeriesDto.java', 'ManagementSeriesDto', 'ManagementSeries'],
  ['backend/src/main/java/com/newsrater/dto/ManagementPreviewDto.java', 'ManagementPreviewDto', 'ManagementPreview'],
  ['backend/src/main/java/com/newsrater/dto/ManagementActionRequest.java', 'ManagementActionRequest', 'ManagementActionRequest'],
  ['backend/src/main/java/com/newsrater/dto/ManagementActionResultDto.java', 'ManagementActionResultDto', 'ManagementActionResult'],
  ['backend/src/main/java/com/newsrater/dto/ManagementRateDto.java', 'ManagementRateDto', 'ManagementRate'],
  ['backend/src/main/java/com/newsrater/dto/ManagementEstimateDto.java', 'ManagementEstimateDto', 'ManagementEstimate'],
  ['backend/src/main/java/com/newsrater/dto/ManagementPointDto.java', 'ManagementPointDto', 'ManagementPoint'],
  ['backend/src/main/java/com/newsrater/dto/ManagementThresholdDto.java', 'ManagementThresholdDto', 'ManagementThreshold'],
  ['backend/src/main/java/com/newsrater/dto/ManagementFactorDto.java', 'ManagementFactorDto', 'ManagementFactor'],
  ['backend/src/main/java/com/newsrater/dto/ManagementCoverageSliceDto.java', 'ManagementCoverageSliceDto', 'ManagementCoverageSlice'],
  ['backend/src/main/java/com/newsrater/dto/ManagementCoverageShareDto.java', 'ManagementCoverageShareDto', 'ManagementCoverageShare'],
  ['backend/src/main/java/com/newsrater/dto/ManagementCoveragePreciseDto.java', 'ManagementCoveragePreciseDto', 'ManagementCoveragePrecise'],
  ['backend/src/main/java/com/newsrater/dto/ManagementCoverageDto.java', 'ManagementCoverageDto', 'ManagementCoverage'],
  ['backend/src/main/java/com/newsrater/dto/ManagementCoverageRowDto.java', 'ManagementCoverageRowDto', 'ManagementCoverageRow'],
  ['backend/src/main/java/com/newsrater/dto/ManagementCoverageCensusDto.java', 'ManagementCoverageCensusDto', 'ManagementCoverageCensus'],
  ['backend/src/main/java/com/newsrater/dto/ManagementCoverageGapDto.java', 'ManagementCoverageGapDto', 'ManagementCoverageGapCount'],
  ['backend/src/main/java/com/newsrater/dto/ManagementCoverageSourceDto.java', 'ManagementCoverageSourceDto', 'ManagementCoverageSource'],
  ['backend/src/main/java/com/newsrater/dto/ManagementCoveragePageDto.java', 'ManagementCoveragePageDto', 'ManagementCoveragePage'],
  ['backend/src/main/java/com/newsrater/dto/ManagementCoverageDeltaDto.java', 'ManagementCoverageDeltaDto', 'ManagementCoverageDelta'],
  ['backend/src/main/java/com/newsrater/dto/ManagementCoverageHistoryPointDto.java', 'ManagementCoverageHistoryPointDto', 'ManagementCoverageHistoryPoint'],
  ['backend/src/main/java/com/newsrater/dto/ManagementCoverageHistoryDto.java', 'ManagementCoverageHistoryDto', 'ManagementCoverageHistory'],
  ['backend/src/main/java/com/newsrater/dto/ManagementSiteDto.java', 'ManagementSiteDto', 'ManagementSite'],
  ['backend/src/main/java/com/newsrater/dto/ManagementAttentionDto.java', 'ManagementAttentionDto', 'ManagementAttention'],
  ['backend/src/main/java/com/newsrater/dto/ManagementMetricDto.java', 'ManagementMetricDto', 'ManagementMetric'],
  ['backend/src/main/java/com/newsrater/dto/ManagementGroupingSummaryDto.java', 'ManagementGroupingSummaryDto', 'ManagementGroupingSummary'],
  ['backend/src/main/java/com/newsrater/dto/ManagementDashboardDto.java', 'ManagementDashboardDto', 'ManagementDashboard'],
  ['backend/src/main/java/com/newsrater/dto/ManagementDashboardChartDto.java', 'ManagementDashboardChartDto', 'ManagementDashboardChart'],
  ['backend/src/main/java/com/newsrater/dto/ManagementActivityItemDto.java', 'ManagementActivityItemDto', 'ManagementActivityItem'],
  ['backend/src/main/java/com/newsrater/dto/ManagementActivityFeedDto.java', 'ManagementActivityFeedDto', 'ManagementActivityFeed'],
  ['backend/src/main/java/com/newsrater/dto/ManagementActivitySummaryDto.java', 'ManagementActivitySummaryDto', 'ManagementActivitySummary'],
  ['backend/src/main/java/com/newsrater/dto/ManagementActivityVolumePointDto.java', 'ManagementActivityVolumePointDto', 'ManagementActivityVolumePoint'],
  ['backend/src/main/java/com/newsrater/dto/ManagementActivityVolumeDto.java', 'ManagementActivityVolumeDto', 'ManagementActivityVolume'],
  ['backend/src/main/java/com/newsrater/dto/ManagementActivityTraceDto.java', 'ManagementActivityTraceDto', 'ManagementActivityTrace'],
  ['backend/src/main/java/com/newsrater/dto/ManagementActivityFieldDto.java', 'ManagementActivityFieldDto', 'ManagementActivityField'],
  ['backend/src/main/java/com/newsrater/dto/ManagementActivityDetailDto.java', 'ManagementActivityDetailDto', 'ManagementActivityDetail'],
  ['backend/src/main/java/com/newsrater/dto/ManagementLiveCountsDto.java', 'ManagementLiveCountsDto', 'ManagementLiveCounts'],
  ['backend/src/main/java/com/newsrater/dto/ManagementLiveEventDto.java', 'ManagementLiveEventDto', 'ManagementLiveEvent'],
  ['backend/src/main/java/com/newsrater/dto/ManagementStoryRowDto.java', 'ManagementStoryRowDto', 'ManagementStoryRow'],
  ['backend/src/main/java/com/newsrater/dto/ManagementStoryCountsDto.java', 'ManagementStoryCountsDto', 'ManagementStoryCounts'],
  ['backend/src/main/java/com/newsrater/dto/ManagementStoryPageDto.java', 'ManagementStoryPageDto', 'ManagementStoryPage'],
  ['backend/src/main/java/com/newsrater/dto/ManagementStoryArticleDto.java', 'ManagementStoryArticleDto', 'ManagementStoryArticle'],
  ['backend/src/main/java/com/newsrater/dto/ManagementDecisionDto.java', 'ManagementDecisionDto', 'ManagementDecision'],
  ['backend/src/main/java/com/newsrater/dto/ManagementTechnicalDto.java', 'ManagementTechnicalDto', 'ManagementTechnical'],
  ['backend/src/main/java/com/newsrater/dto/ManagementEvidenceDto.java', 'ManagementEvidenceDto', 'ManagementEvidence'],
  ['backend/src/main/java/com/newsrater/dto/ManagementSuggestionDto.java', 'ManagementSuggestionDto', 'ManagementSuggestion'],
  ['backend/src/main/java/com/newsrater/dto/ManagementChangeDto.java', 'ManagementChangeDto', 'ManagementChange'],
  ['backend/src/main/java/com/newsrater/dto/ManagementStoryActionsDto.java', 'ManagementStoryActionsDto', 'ManagementStoryActions'],
  ['backend/src/main/java/com/newsrater/dto/ManagementStoryDetailDto.java', 'ManagementStoryDetailDto', 'ManagementStoryDetail'],
  ['backend/src/main/java/com/newsrater/dto/ManagementStoryDevelopmentDto.java', 'ManagementStoryDevelopmentDto', 'ManagementStoryDevelopment'],
  ['backend/src/main/java/com/newsrater/dto/ManagementChangeRequest.java', 'ManagementChangeRequest', 'ManagementChangeRequest'],
  ['backend/src/main/java/com/newsrater/dto/ManagementStoryImpactDto.java', 'ManagementStoryImpactDto', 'ManagementStoryImpact'],
  ['backend/src/main/java/com/newsrater/dto/ManagementChangePreviewDto.java', 'ManagementChangePreviewDto', 'ManagementChangePreview'],
  ['backend/src/main/java/com/newsrater/dto/ManagementChangeResultDto.java', 'ManagementChangeResultDto', 'ManagementChangeResult'],
  ['backend/src/main/java/com/newsrater/dto/ManagementReviewSideDto.java', 'ManagementReviewSideDto', 'ManagementReviewSide'],
  ['backend/src/main/java/com/newsrater/dto/ManagementReviewItemDto.java', 'ManagementReviewItemDto', 'ManagementReviewItem'],
  ['backend/src/main/java/com/newsrater/dto/ManagementReviewCountsDto.java', 'ManagementReviewCountsDto', 'ManagementReviewCounts'],
  ['backend/src/main/java/com/newsrater/dto/ManagementReviewPageDto.java', 'ManagementReviewPageDto', 'ManagementReviewPage'],
  ['backend/src/main/java/com/newsrater/dto/ManagementReviewAnswerRequest.java', 'ManagementReviewAnswerRequest', 'ManagementReviewAnswerRequest'],
  ['backend/src/main/java/com/newsrater/dto/ManagementReviewAnswerResultDto.java', 'ManagementReviewAnswerResultDto', 'ManagementReviewAnswerResult'],
  ['backend/src/main/java/com/newsrater/dto/ManagementReviewHistoryItemDto.java', 'ManagementReviewHistoryItemDto', 'ManagementReviewHistoryItem'],
  ['backend/src/main/java/com/newsrater/dto/ManagementReviewHistoryPageDto.java', 'ManagementReviewHistoryPageDto', 'ManagementReviewHistoryPage'],
  ['backend/src/main/java/com/newsrater/dto/ManagementEvaluationPairDto.java', 'ManagementEvaluationPairDto', 'ManagementEvaluationPair'],
  ['backend/src/main/java/com/newsrater/dto/ManagementEvaluationBatchDto.java', 'ManagementEvaluationBatchDto', 'ManagementEvaluationBatch'],
  ['backend/src/main/java/com/newsrater/dto/ManagementEvaluationLabelRequest.java', 'ManagementEvaluationLabelRequest', 'ManagementEvaluationLabelRequest'],
  ['backend/src/main/java/com/newsrater/dto/ManagementEvaluationLabelResultDto.java', 'ManagementEvaluationLabelResultDto', 'ManagementEvaluationLabelResult'],
  ['backend/src/main/java/com/newsrater/dto/ManagementEvaluationSettingsDto.java', 'ManagementEvaluationSettingsDto', 'ManagementEvaluationSettings'],
  ['backend/src/main/java/com/newsrater/dto/ManagementEvaluationSettingsRequest.java', 'ManagementEvaluationSettingsRequest', 'ManagementEvaluationSettingsRequest'],
  ['backend/src/main/java/com/newsrater/dto/ManagementAccuracyDto.java', 'ManagementAccuracyDto', 'ManagementAccuracy'],
  ['backend/src/main/java/com/newsrater/dto/ManagementAlertDto.java', 'ManagementAlertDto', 'ManagementAlert'],
  ['backend/src/main/java/com/newsrater/dto/ManagementVersionMarkerDto.java', 'ManagementVersionMarkerDto', 'ManagementVersionMarker'],
  ['backend/src/main/java/com/newsrater/dto/ManagementBaselineDto.java', 'ManagementBaselineDto', 'ManagementBaseline'],
  ['backend/src/main/java/com/newsrater/dto/ManagementTargetsDto.java', 'ManagementTargetsDto', 'ManagementTargets'],
  ['backend/src/main/java/com/newsrater/dto/ManagementSizeBinDto.java', 'ManagementSizeBinDto', 'ManagementSizeBin'],
  ['backend/src/main/java/com/newsrater/dto/ManagementPerformanceDto.java', 'ManagementPerformanceDto', 'ManagementPerformance'],
  ['backend/src/main/java/com/newsrater/dto/ManagementPointDetailDto.java', 'ManagementPointDetailDto', 'ManagementPointDetail'],
  ['backend/src/main/java/com/newsrater/dto/ManagementVersionDto.java', 'ManagementVersionDto', 'ManagementVersion'],
  ['backend/src/main/java/com/newsrater/dto/ManagementVersionComparisonDto.java', 'ManagementVersionComparisonDto', 'ManagementVersionComparison'],
  ['backend/src/main/java/com/newsrater/dto/ManagementNewsSourceDto.java', 'ManagementNewsSourceDto', 'ManagementNewsSource'],
  ['backend/src/main/java/com/newsrater/dto/ManagementSourceCountsDto.java', 'ManagementSourceCountsDto', 'ManagementSourceCounts'],
  ['backend/src/main/java/com/newsrater/dto/ManagementSourceCompositionDto.java', 'ManagementSourceCompositionDto', 'ManagementSourceComposition'],
  ['backend/src/main/java/com/newsrater/dto/ManagementSourcePageDto.java', 'ManagementSourcePageDto', 'ManagementSourcePage'],
  ['backend/src/main/java/com/newsrater/dto/ManagementFeedDto.java', 'ManagementFeedDto', 'ManagementFeed'],
  ['backend/src/main/java/com/newsrater/dto/ManagementRatingDto.java', 'ManagementRatingDto', 'ManagementRating'],
  ['backend/src/main/java/com/newsrater/dto/ManagementCollectionRunDto.java', 'ManagementCollectionRunDto', 'ManagementCollectionRun'],
  ['backend/src/main/java/com/newsrater/dto/ManagementApprovalChangeDto.java', 'ManagementApprovalChangeDto', 'ManagementApprovalChange'],
  ['backend/src/main/java/com/newsrater/dto/ManagementRatingChangeDto.java', 'ManagementRatingChangeDto', 'ManagementRatingChange'],
  ['backend/src/main/java/com/newsrater/dto/ManagementSourceArticlePreviewDto.java', 'ManagementSourceArticlePreviewDto', 'ManagementSourceArticlePreview'],
  ['backend/src/main/java/com/newsrater/dto/ManagementSourcePreviewDto.java', 'ManagementSourcePreviewDto', 'ManagementSourcePreview'],
  ['backend/src/main/java/com/newsrater/dto/ManagementSourceDraftRequest.java', 'ManagementSourceDraftRequest', 'ManagementSourceDraft'],
  ['backend/src/main/java/com/newsrater/dto/ManagementSourceHistoryDto.java', 'ManagementSourceHistoryDto', 'ManagementSourceHistory'],
  ['backend/src/main/java/com/newsrater/dto/ManagementNewsSourceDetailDto.java', 'ManagementNewsSourceDetailDto', 'ManagementNewsSourceDetail'],
  ['backend/src/main/java/com/newsrater/dto/ManagementProcessErrorDto.java', 'ManagementProcessErrorDto', 'ManagementProcessError'],
  ['backend/src/main/java/com/newsrater/dto/ManagementProcessDto.java', 'ManagementProcessDto', 'ManagementProcess'],
  ['backend/src/main/java/com/newsrater/dto/ManagementHealthDto.java', 'ManagementHealthDto', 'ManagementHealth'],
  ['backend/src/main/java/com/newsrater/dto/ManagementHealthSummaryDto.java', 'ManagementHealthSummaryDto', 'ManagementHealthSummary'],
  ['backend/src/main/java/com/newsrater/dto/ManagementReviewQueueDto.java', 'ManagementReviewQueueDto', 'ManagementReviewQueue'],
  ['backend/src/main/java/com/newsrater/dto/ManagementIncidentDto.java', 'ManagementIncidentDto', 'ManagementIncident'],
  ['backend/src/main/java/com/newsrater/dto/ManagementInfraDto.java', 'ManagementInfraDto', 'ManagementInfra'],
  ['backend/src/main/java/com/newsrater/dto/ManagementHealthMarkerDto.java', 'ManagementHealthMarkerDto', 'ManagementHealthMarker'],
  ['backend/src/main/java/com/newsrater/dto/ManagementHealthSeriesDto.java', 'ManagementHealthSeriesDto', 'ManagementHealthSeries'],
  ['backend/src/main/java/com/newsrater/dto/ManagementAvailabilityIntervalDto.java', 'ManagementAvailabilityIntervalDto', 'ManagementAvailabilityInterval'],
  ['backend/src/main/java/com/newsrater/dto/ManagementAvailabilityDto.java', 'ManagementAvailabilityDto', 'ManagementAvailability'],
  ['backend/src/main/java/com/newsrater/dto/ManagementAvailabilityReportDto.java', 'ManagementAvailabilityReportDto', 'ManagementAvailabilityReport'],
  ['backend/src/main/java/com/newsrater/dto/ManagementJobDto.java', 'ManagementJobDto', 'ManagementJob'],
  ['backend/src/main/java/com/newsrater/dto/ManagementServiceDetailDto.java', 'ManagementServiceDetailDto', 'ManagementServiceDetail'],
  ['backend/src/main/java/com/newsrater/dto/ManagementHealthConfirmRequest.java', 'ManagementHealthConfirmRequest', 'ManagementHealthConfirmRequest'],
  ['backend/src/main/java/com/newsrater/dto/ManagementHealthRetryRequest.java', 'ManagementHealthRetryRequest', 'ManagementHealthRetryRequest'],
  ['backend/src/main/java/com/newsrater/dto/ManagementIncidentUpdateRequest.java', 'ManagementIncidentUpdateRequest', 'ManagementIncidentUpdateRequest'],
  ['backend/src/main/java/com/newsrater/dto/ManagementHealthActionResultDto.java', 'ManagementHealthActionResultDto', 'ManagementHealthActionResult']
];

function recordFields(file, recordName) {
  const text = fs.readFileSync(path.join(root, file), 'utf8');
  const start = text.indexOf(`public record ${recordName}(`);
  if (start < 0) {
    throw new Error(`${file} has no record ${recordName}`);
  }
  let depth = 0;
  let body = '';
  for (let i = text.indexOf('(', start); i < text.length; i++) {
    const ch = text[i];
    if (ch === '(') depth += 1;
    if (ch === ')') {
      depth -= 1;
      if (depth === 0) break;
    }
    if (depth >= 1 && !(depth === 1 && ch === '(')) body += ch;
  }
  const withoutAnnotations = body.replace(/@\w+(?:\([^)]*\))?/g, ' ');
  return withoutAnnotations
    .split(',')
    .map((part) => part.replace(/\/\*[\s\S]*?\*\//g, ' ').replace(/\/\/.*$/gm, ' ').trim())
    .filter(Boolean)
    .map((part) => part.split(/\s+/).pop());
}

function tsFields(interfaceName) {
  const text = fs.readFileSync(path.join(root, 'frontend/src/app/models.ts'), 'utf8');
  const match = text.match(new RegExp(`export interface ${interfaceName} \\{([\\s\\S]*?)\\n\\}`));
  if (!match) {
    throw new Error(`models.ts has no interface ${interfaceName}`);
  }
  return [...match[1].matchAll(/^\s*(\w+)\??:/gm)].map((found) => found[1]);
}

let failed = false;
for (const [file, recordName, interfaceName] of pairs) {
  const java = recordFields(file, recordName);
  const ts = tsFields(interfaceName);
  const missing = java.filter((name) => !ts.includes(name));
  const extra = ts.filter((name) => !java.includes(name));
  if (missing.length || extra.length) {
    failed = true;
    console.error(
      `${interfaceName} is out of sync with ${recordName}. ` +
        `Update frontend/src/app/models.ts and ${file} in the same change. ` +
        `Missing in TypeScript: ${missing.join(', ') || 'none'}. ` +
        `Missing in Java: ${extra.join(', ') || 'none'}.`
    );
  }
}

if (failed) {
  process.exit(1);
}
console.log('DTO contract matches models.ts');
