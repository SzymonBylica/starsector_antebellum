import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Build-time checks for the mod's data files and jar. Run by build.ps1:
 *   java -cp starsector-core/json.jar tools/Validate.java <modDir> <starsector-core>
 * This tool runs outside the game, so it may use java.nio; the scan at the end keeps such APIs out of the mod jar.
 */
public class Validate {

	/** Option id prefixes handled in Java (AnteDebugCMD isDebugOption) rather than by `$option == id` conditions. */
	static final String[] CODE_HANDLED_OPTION_PREFIXES = {"ante_dbg_"};

	/** Vanilla rule ids this mod replaces on purpose. The replacement must keep the original row and add the war-end gate. */
	static final String[] VANILLA_RULE_OVERRIDES = {"goToTheGABarEventOption"};

	static Path mod;
	static Path core;
	static int errors = 0;
	static int warnings = 0;

	static void error(String msg) { errors++; System.out.println("ERROR: " + msg); }
	static void warn(String msg) { warnings++; System.out.println("WARN:  " + msg); }
	static void info(String msg) { System.out.println("ok:    " + msg); }

	public static void main(String[] args) throws Exception {
		mod = Paths.get(args[0]).toAbsolutePath().normalize();
		core = Paths.get(args[1]).toAbsolutePath().normalize();

		Set<String> modClasses = checkModInfo();
		checkJsonFilesParse();
		JSONObject modSettings = readJson(mod.resolve("data/config/settings.json"));
		Set<String> rulePackages = rulePackages(modSettings);
		checkSettings(modSettings);
		Set<String> factionIds = checkFactions();
		checkEcon(factionIds);
		checkDescriptions();
		checkRules(modClasses, rulePackages);
		checkConsoleCommands(modClasses);
		scanJar(mod.resolve("jars/antebellum.jar"));

		System.out.println();
		System.out.println("Validation finished: " + errors + " error(s), " + warnings + " warning(s).");
		System.exit(errors > 0 ? 1 : 0);
	}

	// ---------------------------------------------------------------- mod_info / jars

	static Set<String> checkModInfo() throws Exception {
		JSONObject info = readJson(mod.resolve("mod_info.json"));
		for (String key : new String[] {"id", "name", "version", "gameVersion", "modPlugin"}) {
			if (!info.has(key)) error("mod_info.json is missing \"" + key + "\"");
		}
		Set<String> classes = new HashSet<>();
		JSONArray jars = info.optJSONArray("jars");
		if (jars == null || jars.length() == 0) error("mod_info.json lists no jars");
		for (int i = 0; jars != null && i < jars.length(); i++) {
			Path jar = mod.resolve(jars.getString(i));
			if (!Files.exists(jar)) { error("jar listed in mod_info.json does not exist: " + jars.getString(i)); continue; }
			classes.addAll(classNames(jar));
		}
		String plugin = info.optString("modPlugin", "");
		if (!classes.contains(plugin)) error("modPlugin class not found in jar: " + plugin);
		JSONArray replace = info.optJSONArray("replace");
		for (int i = 0; replace != null && i < replace.length(); i++) {
			String rel = replace.getString(i);
			if (!Files.exists(mod.resolve(rel))) error("replace target missing in mod: " + rel);
			if (!Files.exists(core.resolve(rel))) warn("replace target does not exist in core (nothing to replace): " + rel);
		}
		info("mod_info.json (" + classes.size() + " classes in jar)");
		return classes;
	}

	static Set<String> classNames(Path jar) throws IOException {
		Set<String> out = new HashSet<>();
		try (ZipFile zip = new ZipFile(jar.toFile())) {
			Enumeration<? extends ZipEntry> en = zip.entries();
			while (en.hasMoreElements()) {
				String name = en.nextElement().getName();
				if (name.endsWith(".class")) out.add(name.substring(0, name.length() - 6).replace('/', '.'));
			}
		}
		return out;
	}

	// ---------------------------------------------------------------- JSON

	static String stripComments(String s) {
		StringBuilder b = new StringBuilder(s.length());
		boolean inString = false;
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (inString) {
				b.append(c);
				if (c == '\\' && i + 1 < s.length()) b.append(s.charAt(++i));
				else if (c == '"') inString = false;
				continue;
			}
			if (c == '"') { inString = true; b.append(c); continue; }
			if (c == '#') {
				while (i < s.length() && s.charAt(i) != '\n') i++;
				b.append('\n');
				continue;
			}
			b.append(c);
		}
		return b.toString();
	}

	static JSONObject readJson(Path p) throws Exception {
		return new JSONObject(stripComments(read(p)));
	}

	static String read(Path p) throws IOException {
		return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
	}

	static void checkJsonFilesParse() throws IOException {
		List<Path> files = new ArrayList<>();
		try (Stream<Path> s = Files.walk(mod.resolve("data"))) {
			s.filter(p -> p.toString().endsWith(".json") || p.toString().endsWith(".faction")).forEach(files::add);
		}
		files.add(mod.resolve("mod_info.json"));
		for (Path p : files) {
			try {
				readJson(p);
			} catch (Exception e) {
				error("JSON does not parse: " + mod.relativize(p) + ": " + e.getMessage());
			}
		}
		info(files.size() + " JSON files parse");
	}

	// ---------------------------------------------------------------- settings

	static Set<String> rulePackages(JSONObject modSettings) throws Exception {
		Set<String> out = new TreeSet<>();
		JSONArray coreList = readJson(core.resolve("data/config/settings.json")).getJSONArray("ruleCommandPackages");
		for (int i = 0; i < coreList.length(); i++) out.add(coreList.getString(i));
		JSONArray modList = modSettings.optJSONArray("ruleCommandPackages");
		for (int i = 0; modList != null && i < modList.length(); i++) out.add(modList.getString(i));
		return out;
	}

	static void checkSettings(JSONObject s) {
		if (!s.has("antebellum_debugMenu")) error("settings.json must define antebellum_debugMenu");
		JSONObject graphics = s.optJSONObject("graphics");
		int count = 0;
		if (graphics != null) {
			for (Iterator<?> it = graphics.keys(); it.hasNext();) {
				JSONObject cat = graphics.optJSONObject((String) it.next());
				if (cat == null) continue;
				for (Iterator<?> it2 = cat.keys(); it2.hasNext();) {
					String path = cat.optString((String) it2.next(), "");
					count++;
					if (!assetExists(path)) error("sprite file not found in mod or core: " + path);
				}
			}
		}
		info("settings.json (" + count + " sprites)");
	}

	static boolean assetExists(String rel) {
		return Files.exists(mod.resolve(rel)) || Files.exists(core.resolve(rel));
	}

	// ---------------------------------------------------------------- CSV

	static List<List<String>> parseCsv(String text) {
		List<List<String>> rows = new ArrayList<>();
		List<String> row = new ArrayList<>();
		StringBuilder field = new StringBuilder();
		boolean quoted = false;
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (quoted) {
				if (c == '"') {
					if (i + 1 < text.length() && text.charAt(i + 1) == '"') { field.append('"'); i++; }
					else quoted = false;
				} else if (c != '\r') {
					field.append(c);
				}
				continue;
			}
			if (c == '"') { quoted = true; continue; }
			if (c == ',') { row.add(field.toString()); field.setLength(0); continue; }
			if (c == '\r') continue;
			if (c == '\n') { row.add(field.toString()); field.setLength(0); rows.add(row); row = new ArrayList<>(); continue; }
			field.append(c);
		}
		if (quoted) throw new IllegalStateException("unterminated quoted field");
		if (field.length() > 0 || !row.isEmpty()) { row.add(field.toString()); rows.add(row); }
		return rows;
	}

	/** Rows as header->value maps; skips blank rows and rows whose first cell starts with '#'. */
	static List<Map<String, String>> readCsv(Path p, String[] expectedHeader) throws IOException {
		List<List<String>> rows = parseCsv(read(p));
		List<Map<String, String>> out = new ArrayList<>();
		if (rows.isEmpty()) { error("empty CSV: " + p); return out; }
		List<String> header = rows.get(0);
		if (expectedHeader != null) {
			for (int i = 0; i < expectedHeader.length; i++) {
				if (i >= header.size() || !header.get(i).trim().equals(expectedHeader[i])) {
					error("unexpected header in " + p.getFileName() + ": " + header + " (expected " + String.join(",", expectedHeader) + ")");
					break;
				}
			}
		}
		for (int r = 1; r < rows.size(); r++) {
			List<String> row = rows.get(r);
			if (row.size() > header.size()) {
				error(p.getFileName() + " row " + r + " has " + row.size() + " cells, header has " + header.size());
			}
			Map<String, String> m = new LinkedHashMap<>();
			for (int i = 0; i < header.size(); i++) m.put(header.get(i).trim(), i < row.size() ? row.get(i) : "");
			String first = row.isEmpty() ? "" : row.get(0).trim();
			boolean blank = true;
			for (String cell : row) if (!cell.trim().isEmpty()) blank = false;
			if (blank || first.startsWith("#")) continue;
			out.add(m);
		}
		return out;
	}

	static Set<String> idColumn(Path p) throws IOException {
		Set<String> ids = new HashSet<>();
		for (Map<String, String> row : readCsv(p, null)) {
			String id = row.get("id");
			if (id != null && !id.trim().isEmpty()) ids.add(id.trim());
		}
		return ids;
	}

	// ---------------------------------------------------------------- factions

	static Set<String> checkFactions() throws Exception {
		Set<String> ids = new TreeSet<>();
		Set<String> voices = new HashSet<>();
		for (Map<String, String> row : readCsv(core.resolve("data/world/factions/factions.csv"), new String[] {"faction"})) {
			JSONObject f = readJson(core.resolve(row.get("faction")));
			ids.add(f.getString("id"));
			JSONObject v = f.optJSONObject("voices");
			for (Iterator<?> it = v == null ? null : v.keys(); it != null && it.hasNext();) {
				JSONObject level = v.getJSONObject((String) it.next());
				for (Iterator<?> it2 = level.keys(); it2.hasNext();) voices.add((String) it2.next());
			}
		}
		Path modCsv = mod.resolve("data/world/factions/factions.csv");
		if (!Files.exists(modCsv)) return ids;
		Set<String> hulls = idColumn(core.resolve("data/hulls/ship_data.csv"));
		Set<String> commodities = idColumn(core.resolve("data/campaign/commodities.csv"));
		for (Map<String, String> row : readCsv(modCsv, new String[] {"faction"})) {
			String rel = row.get("faction").trim();
			Path p = mod.resolve(rel);
			if (!Files.exists(p)) { error("faction file listed in factions.csv not found: " + rel); continue; }
			JSONObject f = readJson(p);
			String id = f.optString("id", "");
			String expected = p.getFileName().toString().replace(".faction", "");
			if (!id.equals(expected)) error(rel + ": id \"" + id + "\" does not match file name");
			for (String key : new String[] {"logo", "crest"}) {
				if (!assetExists(f.optString(key, ""))) error(rel + ": " + key + " image not found: " + f.optString(key));
			}
			JSONArray color = f.optJSONArray("color");
			if (color == null || color.length() != 4) error(rel + ": color must be [r,g,b,a]");
			JSONObject freq = f.optJSONObject("hullFrequency");
			JSONObject freqHulls = freq == null ? null : freq.optJSONObject("hulls");
			if (freqHulls != null) {
				for (Iterator<?> it = freqHulls.keys(); it.hasNext();) {
					String hull = (String) it.next();
					if (!hulls.contains(hull)) error(rel + ": hullFrequency hull not in ship_data.csv: " + hull);
				}
			}
			JSONObject portraits = f.optJSONObject("portraits");
			for (Iterator<?> it = portraits == null ? null : portraits.keys(); it != null && it.hasNext();) {
				JSONArray list = portraits.getJSONArray((String) it.next());
				for (int i = 0; i < list.length(); i++) {
					if (!assetExists(list.getString(i))) error(rel + ": portrait not found: " + list.getString(i));
				}
			}
			JSONObject v = f.optJSONObject("voices");
			for (Iterator<?> it = v == null ? null : v.keys(); it != null && it.hasNext();) {
				JSONObject level = v.getJSONObject((String) it.next());
				for (Iterator<?> it2 = level.keys(); it2.hasNext();) {
					String voice = (String) it2.next();
					if (!voices.contains(voice)) error(rel + ": voice not used by any vanilla faction: " + voice);
				}
			}
			JSONArray illegal = f.optJSONArray("illegalCommodities");
			for (int i = 0; illegal != null && i < illegal.length(); i++) {
				if (!commodities.contains(illegal.getString(i))) error(rel + ": unknown commodity " + illegal.getString(i));
			}
			ids.add(id);
			info("faction " + id);
		}
		return ids;
	}

	// ---------------------------------------------------------------- econ

	static Set<String> vanillaEntityIds() throws IOException {
		Set<String> ids = new HashSet<>();
		Pattern lit = Pattern.compile("\"([a-zA-Z0-9_]+)\"");
		try (Stream<Path> s = Files.walk(core.resolve("data/scripts/world"))) {
			for (Path p : (Iterable<Path>) s.filter(x -> x.toString().endsWith(".java"))::iterator) {
				Matcher m = lit.matcher(read(p));
				while (m.find()) ids.add(m.group(1));
			}
		}
		return ids;
	}

	static void checkEcon(Set<String> factionIds) throws Exception {
		Path dir = mod.resolve("data/campaign/econ");
		if (!Files.isDirectory(dir)) return;
		Set<String> conditions = idColumn(core.resolve("data/campaign/market_conditions.csv"));
		Set<String> industries = idColumn(core.resolve("data/campaign/industries.csv"));
		Set<String> items = idColumn(core.resolve("data/campaign/special_items.csv"));
		Set<String> entities = vanillaEntityIds();
		List<Path> files = new ArrayList<>();
		try (Stream<Path> s = Files.list(dir)) { s.filter(p -> p.toString().endsWith(".json")).forEach(files::add); }
		for (Path p : files) {
			String name = p.getFileName().toString();
			JSONObject econ = readJson(p);
			JSONArray markets = econ.getJSONArray("markets");
			for (int i = 0; i < markets.length(); i++) {
				JSONObject m = markets.getJSONObject(i);
				JSONArray ents = m.getJSONArray("entities");
				String label = name + ":" + ents.getString(0);
				for (int e = 0; e < ents.length(); e++) {
					if (!entities.contains(ents.getString(e))) error(label + ": entity id not created by vanilla sector gen: " + ents.getString(e));
				}
				if (!factionIds.contains(m.getString("faction"))) error(label + ": unknown faction " + m.getString("faction"));
				int size = m.getInt("size");
				int popCount = 0;
				JSONArray conds = m.getJSONArray("startingConditions");
				for (int c = 0; c < conds.length(); c++) {
					String cond = conds.getString(c);
					if (!conditions.contains(cond)) error(label + ": unknown condition " + cond);
					if (cond.startsWith("population_")) {
						popCount++;
						if (!cond.equals("population_" + size)) error(label + ": " + cond + " does not match size " + size);
					}
				}
				if (popCount != 1) error(label + ": needs exactly one population_N condition, found " + popCount);
				JSONArray inds = m.getJSONArray("industries");
				Set<String> present = new HashSet<>();
				for (int k = 0; k < inds.length(); k++) {
					Object o = inds.get(k);
					String ind;
					if (o instanceof JSONArray) {
						JSONArray pair = (JSONArray) o;
						ind = pair.getString(0);
						if (pair.length() > 1 && !items.contains(pair.getString(1))) error(label + ": unknown special item " + pair.getString(1));
					} else {
						ind = (String) o;
					}
					if (!industries.contains(ind)) error(label + ": unknown industry " + ind);
					present.add(ind);
				}
				if (!present.contains("population")) error(label + ": missing population industry");
				if (present.contains("patrolhq") && (present.contains("militarybase") || present.contains("highcommand"))) {
					error(label + ": patrolhq together with a military base or high command");
				}
				if (present.contains("lionsguard") && !m.getString("faction").equals("sindrian_diktat")) {
					warn(label + ": lionsguard on a non-Diktat market");
				}
			}
			info("econ " + name + " (" + markets.length() + " markets)");
		}
	}

	// ---------------------------------------------------------------- descriptions

	static void checkDescriptions() throws IOException {
		Path p = mod.resolve("data/strings/descriptions.csv");
		if (!Files.exists(p)) return;
		String[] header = {"id", "type", "text1", "text2", "text3", "text4", "text5", "notes"};
		Set<String> coreKeys = new HashSet<>();
		for (Map<String, String> row : readCsv(core.resolve("data/strings/descriptions.csv"), header)) {
			coreKeys.add(row.get("id").trim() + "|" + row.get("type").trim());
		}
		Set<String> seen = new HashSet<>();
		List<Map<String, String>> rows = readCsv(p, header);
		for (Map<String, String> row : rows) {
			String key = row.get("id").trim() + "|" + row.get("type").trim();
			if (!seen.add(key)) error("duplicate description " + key);
			if (!coreKeys.contains(key)) warn("description is new rather than an override: " + key);
			if (row.get("text1").trim().isEmpty()) error("description " + key + " has empty text1");
		}
		info("descriptions.csv (" + rows.size() + " rows)");
	}

	// ---------------------------------------------------------------- rules

	static final Pattern OPTION_EQ = Pattern.compile("\\$option\\s*==\\s*([A-Za-z0-9_]+)");
	static final Pattern OPTION_SET = Pattern.compile("\\$option\\s*=\\s*([A-Za-z0-9_]+)");

	static Set<String> optionIds(String options) {
		Set<String> out = new HashSet<>();
		for (String line : options.split("\n")) {
			line = line.trim();
			if (line.isEmpty()) continue;
			String[] parts = line.split(":", 3);
			if (parts.length == 3 && parts[0].matches("\\d+")) out.add(parts[1].trim());
			else if (parts.length >= 2) out.add(parts[0].trim());
		}
		return out;
	}

	static void checkRules(Set<String> modClasses, Set<String> packages) throws IOException {
		Path p = mod.resolve("data/campaign/rules.csv");
		if (!Files.exists(p)) return;
		String[] header = {"id", "trigger", "conditions", "script", "text", "options", "notes"};
		List<Map<String, String>> coreRules = readCsv(core.resolve("data/campaign/rules.csv"), header);
		List<Map<String, String>> modRules = readCsv(p, header);

		Set<String> coreIds = new HashSet<>();
		Set<String> offered = new HashSet<>();
		Set<String> handled = new HashSet<>();
		for (Map<String, String> r : coreRules) {
			coreIds.add(r.get("id").trim());
			offered.addAll(optionIds(r.get("options")));
			collect(OPTION_EQ, r.get("conditions"), handled);
			collect(OPTION_SET, r.get("script"), offered);
		}

		Set<String> commands = new HashSet<>();
		for (String jar : new String[] {"starfarer.api.jar", "starfarer_obf.jar"}) {
			for (String cls : classNames(core.resolve(jar))) addCommand(commands, cls, packages);
		}
		for (String cls : modClasses) addCommand(commands, cls, packages);

		Set<String> ids = new HashSet<>();
		Set<String> modOffered = new HashSet<>();
		Set<String> modHandled = new HashSet<>();
		for (Map<String, String> r : modRules) {
			String id = r.get("id").trim();
			if (id.isEmpty()) { error("rules.csv row with empty id (trigger " + r.get("trigger") + ")"); continue; }
			if (!ids.add(id)) error("duplicate rule id " + id);
			if (coreIds.contains(id) && !isVanillaOverride(id)) error("rule id clashes with a vanilla rule: " + id);
			if (r.get("trigger").trim().isEmpty()) error("rule " + id + " has no trigger");
			for (String col : new String[] {"conditions", "script"}) {
				for (String line : r.get(col).split("\n")) {
					String t = line.trim();
					if (t.startsWith("!")) t = t.substring(1).trim();
					if (t.isEmpty() || t.startsWith("$") || t.startsWith("#")) continue;
					String cmd = t.split("\\s+")[0];
					if (cmd.matches("[A-Z][A-Za-z0-9_]*") && !commands.contains(cmd)) {
						error("rule " + id + " uses unknown rule command " + cmd);
					}
				}
			}
			modOffered.addAll(optionIds(r.get("options")));
			checkOptionColons(id, r.get("options"));
			collect(OPTION_SET, r.get("script"), modOffered);
			collect(OPTION_EQ, r.get("conditions"), modHandled);
		}
		for (String opt : modOffered) {
			boolean codeHandled = false;
			for (String prefix : CODE_HANDLED_OPTION_PREFIXES) codeHandled |= opt.startsWith(prefix);
			if (!handled.contains(opt) && !modHandled.contains(opt) && !codeHandled && !opt.equals("defaultLeave")) {
				error("option " + opt + " is offered but no DialogOptionSelected rule handles it");
			}
		}
		for (String opt : modHandled) {
			boolean codeHandled = false;
			for (String prefix : CODE_HANDLED_OPTION_PREFIXES) codeHandled |= opt.startsWith(prefix);
			if (!offered.contains(opt) && !modOffered.contains(opt) && !codeHandled) {
				error("rule handles option " + opt + " which nothing offers (typo?)");
			}
		}
		info("rules.csv (" + modRules.size() + " rules)");
	}

	static boolean isVanillaOverride(String id) {
		for (String allowed : VANILLA_RULE_OVERRIDES) if (allowed.equals(id)) return true;
		return false;
	}

	/**
	 * The game splits an option line on every colon. With an order prefix it keeps only the
	 * third field as the label, so a colon in the label truncates the visible text.
	 */
	static void checkOptionColons(String ruleId, String options) {
		if (options == null) return;
		for (String line : options.split("\n")) {
			line = line.trim();
			if (line.isEmpty() || line.startsWith("#")) continue;
			String[] parts = line.split(":");
			boolean ordered = parts.length >= 1 && parts[0].matches("\\d+(\\.\\d+)?");
			int allowed = ordered ? 3 : 2;
			if (parts.length > allowed) {
				error("rule " + ruleId + " option text contains a colon, which truncates the label: " + line);
			}
		}
	}

	static void collect(Pattern p, String text, Set<String> out) {
		Matcher m = p.matcher(text == null ? "" : text);
		while (m.find()) out.add(m.group(1));
	}

	static void addCommand(Set<String> commands, String cls, Set<String> packages) {
		int dot = cls.lastIndexOf('.');
		if (dot < 0 || cls.contains("$")) return;
		if (packages.contains(cls.substring(0, dot))) commands.add(cls.substring(dot + 1));
	}

	// ---------------------------------------------------------------- console commands

	static void checkConsoleCommands(Set<String> modClasses) throws IOException {
		Path p = mod.resolve("data/console/commands.csv");
		if (!Files.exists(p)) return;
		List<Map<String, String>> rows = readCsv(p, new String[] {"command", "class", "tags", "syntax", "help"});
		Set<String> names = new HashSet<>();
		for (Map<String, String> row : rows) {
			String name = row.get("command").trim();
			if (!names.add(name.toLowerCase())) error("duplicate console command " + name);
			if (!modClasses.contains(row.get("class").trim())) error("console command " + name + " class not in jar: " + row.get("class"));
		}
		info("console commands.csv (" + rows.size() + " commands)");
	}

	// ---------------------------------------------------------------- sandbox scan

	static final String[] FORBIDDEN_PREFIXES = {
		"java/lang/reflect/", "java/lang/invoke/", "java/io/File", "java/io/RandomAccessFile", "java/nio/",
		"java/net/", "java/lang/ProcessBuilder", "java/lang/Runtime;", "java/lang/ClassLoader", "sun/", "jdk/internal/",
	};
	static final Set<String> FORBIDDEN_MEMBERS = Set.of(
		"forName", "getDeclaredMethod", "getDeclaredMethods", "getDeclaredField", "getDeclaredFields",
		"getDeclaredConstructor", "getDeclaredConstructors", "setAccessible", "getMethod", "getField");

	static void scanJar(Path jar) throws IOException {
		if (!Files.exists(jar)) return;
		int scanned = 0;
		try (ZipFile zip = new ZipFile(jar.toFile())) {
			Enumeration<? extends ZipEntry> en = zip.entries();
			while (en.hasMoreElements()) {
				ZipEntry entry = en.nextElement();
				if (!entry.getName().endsWith(".class")) continue;
				scanned++;
				try (InputStream in = zip.getInputStream(entry)) {
					scanClass(entry.getName(), readAll(in));
				}
			}
		}
		info("sandbox scan of " + scanned + " classes");
	}

	static byte[] readAll(InputStream in) throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		byte[] buf = new byte[8192];
		int n;
		while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
		return out.toByteArray();
	}

	static void scanClass(String name, byte[] bytes) throws IOException {
		DataInputStream in = new DataInputStream(new java.io.ByteArrayInputStream(bytes));
		if (in.readInt() != 0xCAFEBABE) { error(name + ": not a class file"); return; }
		in.readUnsignedShort();
		int major = in.readUnsignedShort();
		if (major > 61) error(name + ": class file version " + major + " is newer than Java 17 (61)");
		int count = in.readUnsignedShort();
		for (int i = 1; i < count; i++) {
			int tag = in.readUnsignedByte();
			switch (tag) {
				case 1: {
					String s = in.readUTF();
					for (String bad : FORBIDDEN_PREFIXES) {
						if (s.contains(bad)) error(name + ": references sandbox-forbidden API " + s);
					}
					if (s.equals("java/lang/Runtime")) error(name + ": references sandbox-forbidden API " + s);
					if (FORBIDDEN_MEMBERS.contains(s)) error(name + ": references reflective member " + s);
					break;
				}
				case 3: case 4: in.readInt(); break;
				case 5: case 6: in.readLong(); i++; break;
				case 7: case 8: case 16: case 19: case 20: in.readUnsignedShort(); break;
				case 9: case 10: case 11: case 12: case 17: in.readInt(); break;
				case 15: in.readUnsignedByte(); in.readUnsignedShort(); break;
				case 18: in.readInt(); error(name + ": uses invokedynamic (lambda or indy string concat)"); break;
				default: error(name + ": unknown constant pool tag " + tag); return;
			}
		}
	}
}
