// CSV の欄に書く文字。読む側 (公開済みのアプリも) は囲みを知らず、カンマと改行で切るだけなので、
// 区切りになる文字は見た目の近い字に替えて書く。common の csvField (CsvField.kt) と同じ規則
export function csvField(value: string): string {
  return value.replace(/,/g, '，').replace(/\r\n|\r|\n/g, ' ');
}
