/* @plugin
{
  "id": "builtin.smart-quotes",
  "name": "Ёлочки «»",
  "version": "1.2",
  "author": "Expressive Keyboard",
  "description": "Мод: кавычка \" сама становится « или » — в зависимости от того, открываете вы цитату или закрываете. Пример события key.",
  "icon": "«»",
  "permissions": ["read_text"],
  "enabledByDefault": false
}
*/

var GUILLEMET_LANGS = {
  ru: 1, uk: 1, be: 1, kk: 1, ky: 1, tg: 1, tt: 1, ba: 1, mn: 1,
  fr: 1, it: 1, no: 1, nb: 1, nn: 1, hy: 1, az: 1, ka: 1, el: 1, ca: 1, sq: 1
};

kb.on("key", function (e) {
  if (e.text !== "\"") return;
  var lang = String(kb.language() || "").toLowerCase();
  var base = lang.split(/[-_]/)[0];
  // Не подменяем " на «» в английской и других раскладках, где ёлочки не используются.
  if (lang && lang !== "de-ch" && !GUILLEMET_LANGS[base]) return;
  var before = kb.textBefore(1);
  // Закрывающая — после буквы, цифры, конца фразы или уже открытой кавычки:
  // «слово" → «слово», «" → «», (текст)" → (текст)». Иначе открывающая.
  // Раньше « и „ считались началом фразы, и две кавычки подряд давали «« вместо «».
  var letter = before !== "" && before.toLowerCase() !== before.toUpperCase();
  var closing = letter || /[0-9.,!?;:…)\]]$/.test(before) || before === "«" || before === "„" || before === "“";
  return closing ? "»" : "«";
});
