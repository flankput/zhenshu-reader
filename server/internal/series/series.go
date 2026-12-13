package series

import (
	"crypto/sha256"
	"encoding/hex"
	"path"
	"regexp"
	"sort"
	"strconv"
	"strings"
)

type ParsedSeriesName struct {
	RawName           string
	BaseTitle         string
	NormalizedTitle   string
	SeriesKey         string
	SegmentLabel      string
	IsPureSegmentName bool
}

var (
	extPattern         = regexp.MustCompile(`(?i)\.(?:txt|md|markdown|pdf|docx|zip)$`)
	multiSpacePattern  = regexp.MustCompile(`\s+`)
	normStripPattern   = regexp.MustCompile(`[\s《》·\-_:：]`)
	trailingSepPattern = regexp.MustCompile(`[\s_\-·]+$`)

	cnDigits = `[0-9零〇一二三四五六七八九十百千万两]+`

	bracketPatterns = []*regexp.Regexp{
		regexp.MustCompile(`\s*[\(\[]\s*(第\s*` + cnDigits + `\s*[-~至到]\s*第?\s*` + cnDigits + `\s*[章回卷节篇话集])\s*[\)\]]$`),
		regexp.MustCompile(`\s*[\(\[]\s*([0-9]+\s*[-~至到]\s*[0-9]+\s*[章回卷节篇话集])\s*[\)\]]$`),
		regexp.MustCompile(`\s*[\(\[]\s*(第\s*` + cnDigits + `\s*[章回卷节篇话集部册])\s*[\)\]]$`),
		regexp.MustCompile(`\s*[\(\[]\s*((?:卷|部|篇)\s*` + cnDigits + `)\s*[\)\]]$`),
		regexp.MustCompile(`(?i)\s*[\(\[]\s*((?:Part|Pt|Vol|Volume|Ch|Chapter|Book|Ep)\s*\.?\s*[0-9]+(?:\s*[-~]\s*[0-9]+)?)\s*[\)\]]$`),
		regexp.MustCompile(`\s*[\(\[]\s*(上|中|下|终|完结|大结局|序章|序言|楔子|尾声|后记|番外[0-9一二三四五六七八九十]*|续[0-9一二三四五六七八九十]*)\s*[\)\]]$`),
		regexp.MustCompile(`\s*[\(\[]\s*([0-9]{1,3})\s*[\)\]]$`),
	}

	tailPatterns = []*regexp.Regexp{
		regexp.MustCompile(`(?:^|[\s_\-·]*)(第\s*` + cnDigits + `\s*[-~至到]\s*第?\s*` + cnDigits + `\s*[章回卷节篇话集])$`),
		regexp.MustCompile(`(?:^|[\s_\-·]+)([0-9]+\s*[-~至到]\s*[0-9]+\s*[章回卷节篇话集])$`),
		regexp.MustCompile(`(?:^|[\s_\-·]*)(第\s*` + cnDigits + `\s*[章回卷节篇话集部册])$`),
		regexp.MustCompile(`(?:^|[\s_\-·]+)((?:卷|部|篇)\s*` + cnDigits + `)$`),
		regexp.MustCompile(`(?i)(?:^|[\s_\-·]+)((?:Part|Pt|Vol|Volume|Ch|Chapter|Book|Ep)\s*\.?\s*[0-9]+(?:\s*[-~]\s*[0-9]+)?)$`),
		regexp.MustCompile(`(?:^|[\s_\-·]+)(上|中|下|终|完结|大结局|序章|序言|楔子|尾声|后记|番外[0-9一二三四五六七八九十]*|续[0-9一二三四五六七八九十]*)$`),
		regexp.MustCompile(`(?:^|[\s_\-·]+)([0-9]{1,3})$`),
	}

	allStripPatterns = append(append([]*regexp.Regexp{}, bracketPatterns...), tailPatterns...)

	numberExtractRegex = regexp.MustCompile(`[0-9]+`)
	cnSegExtractRegex  = regexp.MustCompile(`第\s*(` + cnDigits + `)\s*[章回卷节篇话集部册]`)
)

func StripExtAndNormalize(raw string) string {
	noExt := extPattern.ReplaceAllString(strings.TrimSpace(raw), "")
	var b strings.Builder
	b.Grow(len(noExt))
	for _, r := range noExt {
		switch r {
		case '\u3000':
			b.WriteRune(' ')
		case '（':
			b.WriteRune('(')
		case '）':
			b.WriteRune(')')
		case '【':
			b.WriteRune('[')
		case '】':
			b.WriteRune(']')
		case '～':
			b.WriteRune('~')
		case '—', '–', '－':
			b.WriteRune('-')
		default:
			b.WriteRune(r)
		}
	}
	return strings.TrimSpace(multiSpacePattern.ReplaceAllString(b.String(), " "))
}

func NormalizeTitle(title string) string {
	return strings.ToLower(normStripPattern.ReplaceAllString(title, ""))
}

func SeriesKeyFromNormalized(normalizedTitle string) string {
	if normalizedTitle == "" {
		return ""
	}
	sum := sha256.Sum256([]byte(normalizedTitle))
	return "series:" + hex.EncodeToString(sum[:])[:16]
}

func SeriesKeyFromTitle(title string) string {
	return SeriesKeyFromNormalized(NormalizeTitle(title))
}

func ParseFileName(rawName string) ParsedSeriesName {
	cleaned := StripExtAndNormalize(rawName)
	current := cleaned
	var stripped []string

	for round := 0; round < 4; round++ {
		if current == "" {
			break
		}
		matched := false
		for _, pat := range allStripPatterns {
			loc := pat.FindStringSubmatchIndex(current)
			if loc != nil {
				label := strings.TrimSpace(current[loc[2]:loc[3]])
				if label != "" {
					stripped = append(stripped, label)
				}
				current = strings.TrimSpace(trailingSepPattern.ReplaceAllString(current[:loc[0]], ""))
				matched = true
				break
			}
		}
		if !matched {
			break
		}
	}

	baseTitle := strings.TrimFunc(current, func(r rune) bool {
		return r == ' ' || r == '\t' || r == '\n' || r == '\r' || r == '-' || r == '_' || r == '·' || r == '《' || r == '》'
	})
	normalizedTitle := NormalizeTitle(baseTitle)
	isPure := normalizedTitle == ""
	key := SeriesKeyFromNormalized(normalizedTitle)

	// reverse stripped
	for i, j := 0, len(stripped)-1; i < j; i, j = i+1, j-1 {
		stripped[i], stripped[j] = stripped[j], stripped[i]
	}

	return ParsedSeriesName{
		RawName:           rawName,
		BaseTitle:         baseTitle,
		NormalizedTitle:   normalizedTitle,
		SeriesKey:         key,
		SegmentLabel:      strings.Join(stripped, " "),
		IsPureSegmentName: isPure,
	}
}

type GroupInput struct {
	ID        string
	RelPath   string
	EntryKind string
	Title     string
}

type GroupOutput struct {
	ID           string
	SeriesKey    string
	SeriesTitle  string
	SegmentLabel string
	SegmentOrder int
}

func parseSegmentOrderHint(label, fileName string, fallbackOrder int) int {
	if m := numberExtractRegex.FindString(label); m != "" {
		if n, err := strconv.Atoi(m); err == nil {
			return n
		}
	}
	if m := cnSegExtractRegex.FindStringSubmatch(label); len(m) > 1 {
		if n := parseChineseNumberSimple(m[1]); n > 0 {
			return n
		}
	}
	if m := numberExtractRegex.FindString(fileName); m != "" {
		if n, err := strconv.Atoi(m); err == nil {
			return n
		}
	}
	return fallbackOrder
}

func parseChineseNumberSimple(s string) int {
	digits := map[rune]int{
		'零': 0, '〇': 0, '一': 1, '二': 2, '两': 2,
		'三': 3, '四': 4, '五': 5, '六': 6, '七': 7, '八': 8, '九': 9,
	}
	units := map[rune]int{'十': 10, '百': 100, '千': 1000, '万': 10000}
	total, section, num := 0, 0, 0
	for _, r := range s {
		if d, ok := digits[r]; ok {
			num = num*10 + d
			continue
		}
		if u, ok := units[r]; ok {
			if u == 10000 {
				if section+num == 0 {
					section = 1
				} else {
					section += num
				}
				total += section * u
				section = 0
				num = 0
			} else {
				v := num
				if v == 0 && u == 10 && section == 0 {
					v = 1
				}
				section += v * u
				num = 0
			}
		}
	}
	return total + section + num
}

// ResolveDirectoryGroups applies the directory vs category guard defined in design §6.1.
func ResolveDirectoryGroups(items []GroupInput) map[string]GroupOutput {
	out := make(map[string]GroupOutput, len(items))
	byDir := make(map[string][]GroupInput)

	for _, it := range items {
		normRel := strings.ReplaceAll(it.RelPath, "\\", "/")
		dirRel := path.Dir(normRel)
		if dirRel == "." {
			dirRel = ""
		}
		if it.EntryKind == "FOLDER_ZIP" || dirRel == "" {
			fileName := path.Base(normRel)
			parsed := ParseFileName(fileName)
			title := parsed.BaseTitle
			if title == "" {
				title = it.Title
			}
			key := parsed.SeriesKey
			if key == "" {
				key = SeriesKeyFromTitle(title)
			}
			out[it.ID] = GroupOutput{
				ID:           it.ID,
				SeriesKey:    key,
				SeriesTitle:  title,
				SegmentLabel: parsed.SegmentLabel,
				SegmentOrder: 1,
			}
			continue
		}
		byDir[dirRel] = append(byDir[dirRel], it)
	}

	for dirRel, dirItems := range byDir {
		dirName := path.Base(dirRel)
		normDir := NormalizeTitle(dirName)

		isSameBookDir := false
		if len(dirItems) >= 2 && normDir != "" {
			allMatch := true
			for _, it := range dirItems {
				parsed := ParseFileName(path.Base(strings.ReplaceAll(it.RelPath, "\\", "/")))
				if !parsed.IsPureSegmentName && parsed.NormalizedTitle != normDir {
					allMatch = false
					break
				}
			}
			isSameBookDir = allMatch
		}

		if isSameBookDir {
			dirKey := SeriesKeyFromNormalized(normDir)
			sorted := append([]GroupInput(nil), dirItems...)
			sort.Slice(sorted, func(i, j int) bool {
				return sorted[i].RelPath < sorted[j].RelPath
			})
			for idx, it := range sorted {
				fileName := path.Base(strings.ReplaceAll(it.RelPath, "\\", "/"))
				parsed := ParseFileName(fileName)
				order := parseSegmentOrderHint(parsed.SegmentLabel, fileName, idx+1)
				label := parsed.SegmentLabel
				if label == "" {
					label = StripExtAndNormalize(fileName)
				}
				out[it.ID] = GroupOutput{
					ID:           it.ID,
					SeriesKey:    dirKey,
					SeriesTitle:  dirName,
					SegmentLabel: label,
					SegmentOrder: order,
				}
			}
		} else {
			for _, it := range dirItems {
				fileName := path.Base(strings.ReplaceAll(it.RelPath, "\\", "/"))
				parsed := ParseFileName(fileName)
				title := parsed.BaseTitle
				if title == "" {
					title = it.Title
				}
				key := parsed.SeriesKey
				if key == "" {
					key = SeriesKeyFromTitle(title)
				}
				order := parseSegmentOrderHint(parsed.SegmentLabel, fileName, 1)
				out[it.ID] = GroupOutput{
					ID:           it.ID,
					SeriesKey:    key,
					SeriesTitle:  title,
					SegmentLabel: parsed.SegmentLabel,
					SegmentOrder: order,
				}
			}
		}
	}

	// For root-level flat files sharing the same SeriesKey, assign deterministic SegmentOrder.
	byKey := make(map[string][]GroupInput)
	for _, it := range items {
		normRel := strings.ReplaceAll(it.RelPath, "\\", "/")
		if path.Dir(normRel) == "." && it.EntryKind != "FOLDER_ZIP" {
			g := out[it.ID]
			if g.SeriesKey != "" {
				byKey[g.SeriesKey] = append(byKey[g.SeriesKey], it)
			}
		}
	}
	for _, group := range byKey {
		if len(group) < 2 {
			continue
		}
		sort.Slice(group, func(i, j int) bool {
			return group[i].RelPath < group[j].RelPath
		})
		for idx, it := range group {
			g := out[it.ID]
			fileName := path.Base(strings.ReplaceAll(it.RelPath, "\\", "/"))
			g.SegmentOrder = parseSegmentOrderHint(g.SegmentLabel, fileName, idx+1)
			out[it.ID] = g
		}
	}

	return out
}
