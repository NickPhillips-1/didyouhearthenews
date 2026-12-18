import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');

const pairs = [
  ['backend/src/main/java/com/newsrater/dto/StoryDto.java', 'StoryDto', 'Story'],
  ['backend/src/main/java/com/newsrater/dto/StorySummaryDto.java', 'StorySummaryDto', 'StorySummary'],
  ['backend/src/main/java/com/newsrater/dto/StorySearchHitDto.java', 'StorySearchHitDto', 'StorySearchHit'],
  ['backend/src/main/java/com/newsrater/dto/SideHeadlineDto.java', 'SideHeadlineDto', 'SideHeadline'],
  ['backend/src/main/java/com/newsrater/dto/CoveragePointDto.java', 'CoveragePointDto', 'CoveragePoint'],
  ['backend/src/main/java/com/newsrater/dto/RatedSourceDto.java', 'RatedSourceDto', 'RatedSource'],
  ['backend/src/main/java/com/newsrater/dto/ArticleDto.java', 'ArticleDto', 'Article'],
  ['backend/src/main/java/com/newsrater/dto/BiasDistributionDto.java', 'BiasDistributionDto', 'BiasDistribution'],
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
  ['backend/src/main/java/com/newsrater/dto/ManagementActionResultDto.java', 'ManagementActionResultDto', 'ManagementActionResult']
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
