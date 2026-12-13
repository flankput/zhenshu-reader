package series

import "testing"

const expectedStarSeaKey = "series:d49f3746bbcc98eb"

func TestCrossPlatformVectors(t *testing.T) {
	cases := []struct {
		input     string
		baseTitle string
		label     string
		isPure    bool
	}{
		{"星海纪元 第1-3章.docx", "星海纪元", "第1-3章", false},
		{"星海纪元_02.txt", "星海纪元", "02", false},
		{"星海纪元（番外一）.md", "星海纪元", "番外一", false},
		{"《星海纪元》-Part 2.pdf", "星海纪元", "Part 2", false},
		{"星海纪元-上.txt", "星海纪元", "上", false},
		{"三体.txt", "三体", "", false},
		{"第6-10章.docx", "", "第6-10章", true},
		{"03.txt", "", "03", true},
	}

	for _, tc := range cases {
		got := ParseFileName(tc.input)
		if got.BaseTitle != tc.baseTitle {
			t.Fatalf("%s: baseTitle got %q want %q", tc.input, got.BaseTitle, tc.baseTitle)
		}
		if got.SegmentLabel != tc.label {
			t.Fatalf("%s: segmentLabel got %q want %q", tc.input, got.SegmentLabel, tc.label)
		}
		if got.IsPureSegmentName != tc.isPure {
			t.Fatalf("%s: isPure got %v want %v", tc.input, got.IsPureSegmentName, tc.isPure)
		}
		if tc.baseTitle == "星海纪元" && got.SeriesKey != expectedStarSeaKey {
			t.Fatalf("%s: seriesKey got %q want %q", tc.input, got.SeriesKey, expectedStarSeaKey)
		}
		if tc.isPure && got.SeriesKey != "" {
			t.Fatalf("%s: expected empty seriesKey, got %q", tc.input, got.SeriesKey)
		}
	}
}

func TestResolveDirectoryGroupsCategoryGuard(t *testing.T) {
	items := []GroupInput{
		{ID: "cat1", RelPath: "科幻/alpha_a.txt", EntryKind: "FILE", Title: "alpha_a"},
		{ID: "cat2", RelPath: "科幻/alpha_b.txt", EntryKind: "FILE", Title: "alpha_b"},
		{ID: "book1", RelPath: "云端纪事/第1-2章.docx", EntryKind: "FILE", Title: "第1-2章"},
		{ID: "book2", RelPath: "云端纪事/第3-4章.md", EntryKind: "FILE", Title: "第3-4章"},
		{ID: "flat1", RelPath: "星海纪元 第1-3章.docx", EntryKind: "FILE", Title: "星海纪元 第1-3章"},
		{ID: "flat2", RelPath: "星海纪元 第4-6章.md", EntryKind: "FILE", Title: "星海纪元 第4-6章"},
	}

	groups := ResolveDirectoryGroups(items)
	if groups["cat1"].SeriesKey == groups["cat2"].SeriesKey {
		t.Fatalf("category directory must not merge different books: %v vs %v", groups["cat1"], groups["cat2"])
	}
	if groups["book1"].SeriesKey != groups["book2"].SeriesKey || groups["book1"].SeriesTitle != "云端纪事" {
		t.Fatalf("same-book directory should merge under 云端纪事: %v vs %v", groups["book1"], groups["book2"])
	}
	if groups["book1"].SegmentOrder >= groups["book2"].SegmentOrder {
		t.Fatalf("expected ascending segmentOrder: %d vs %d", groups["book1"].SegmentOrder, groups["book2"].SegmentOrder)
	}
	if groups["flat1"].SeriesKey != expectedStarSeaKey || groups["flat2"].SeriesKey != expectedStarSeaKey {
		t.Fatalf("flat files should share seriesKey: %v vs %v", groups["flat1"], groups["flat2"])
	}
}

func TestChineseDigitSequenceOrder(t *testing.T) {
	group := ResolveDirectoryGroups([]GroupInput{
		{ID: "a", RelPath: "山海 第一〇二章.txt", Title: "山海 第一〇二章"},
		{ID: "b", RelPath: "山海 第十二章.txt", Title: "山海 第十二章"},
	})
	if group["a"].SegmentOrder != 102 || group["b"].SegmentOrder != 12 {
		t.Fatalf("unexpected chapter order: %v", group)
	}
}
