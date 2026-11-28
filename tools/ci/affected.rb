#!/usr/bin/env ruby
# frozen_string_literal: true

# Stage-aware CI: which jobs, and which diagram families' conformance fixtures, a change needs.
# The map is tools/ci/stages.yml; docs/testing.md ("Stage-aware CI") explains it.
#
#   ruby tools/ci/affected.rb --base REV           files from `git diff --name-only REV...HEAD`
#   ruby tools/ci/affected.rb --files PATH...      the given paths (to try the map)
#   ruby tools/ci/affected.rb --all [--reason WHY] everything (pushes to main, nightly, on demand, [full-ci])
#   ruby tools/ci/affected.rb --lint               the map's guards over the whole tree, nothing else
#
# --base, --files and --all also run the guards. Output: a report on stdout, the same as Markdown in
# $GITHUB_STEP_SUMMARY, and `name=value` lines in $GITHUB_OUTPUT (each job true or false, `families`
# as `all`, `none` or a comma-separated list for MERFOLK_FAMILIES, `full` true or false) when those are
# set. Exits 1 when a guard fails (a per-family file that uses another family's declarations without a
# `uses` entry) or the map is malformed; an unmapped core file is a warning and runs everything.
#
# Plain Ruby with its standard library (YAML included): ruby is on GitHub's Ubuntu and macOS images.

require 'yaml'
require 'open3'

ROOT = File.expand_path('../..', __dir__)
MAP_PATH = File.join(ROOT, 'tools/ci/stages.yml')
FNM = File::FNM_PATHNAME | File::FNM_EXTGLOB | File::FNM_DOTMATCH

class MapError < StandardError; end

# A glob from the map. `dir/**` means every file under dir, as in .gitignore.
def glob_match?(pattern, path)
  pattern = "#{pattern}/*" if pattern.end_with?('/**')
  File.fnmatch?(pattern, path, FNM)
end

class StageMap
  attr_reader :jobs, :families, :uses, :rules, :family_dirs, :shared_stems, :shared_dirs, :core_sources, :test_sources

  def initialize(path)
    data = YAML.safe_load(File.read(path))
    raise MapError, "#{path}: not a mapping" unless data.is_a?(Hash)

    @jobs = data.fetch('jobs') { raise MapError, 'jobs: missing' }
    @families = data.fetch('families') { raise MapError, 'families: missing' }
    @uses = data.fetch('uses', {}) || {}
    @family_dirs = data.fetch('family_dirs') { raise MapError, 'family_dirs: missing' }
    @shared_stems = data.fetch('shared_stems') { raise MapError, 'shared_stems: missing' }
    @shared_dirs = data.fetch('shared_dirs') { raise MapError, 'shared_dirs: missing' }
    @core_sources = data.fetch('core_sources') { raise MapError, 'core_sources: missing' }
    @test_sources = data.fetch('test_sources') { raise MapError, 'test_sources: missing' }
    @rules = data.fetch('rules') { raise MapError, 'rules: missing' }
    @job_requires = data.fetch('job_requires', {}) || {}
    validate
  end

  def validate
    raise MapError, 'jobs: must map job names to descriptions' unless @jobs.is_a?(Hash) && !@jobs.empty?
    raise MapError, 'families: must map family names to file patterns' unless @families.is_a?(Hash) && !@families.empty?
    @families.each do |f, stems|
      raise MapError, "families.#{f}: must be a list of file name patterns" unless stems.is_a?(Array) && !stems.empty?
    end
    @uses.each do |f, others|
      raise MapError, "uses.#{f}: not a family" unless @families.key?(f)
      Array(others).each { |o| raise MapError, "uses.#{f}: #{o} is not a family" unless @families.key?(o) }
    end
    %w[family_dirs shared_dirs core_sources test_sources].each do |key|
      list = instance_variable_get("@#{key}")
      raise MapError, "#{key}: must be a list of globs" unless list.is_a?(Array) && !list.empty?
    end
    %w[family_dirs shared_dirs].each do |key|
      instance_variable_get("@#{key}").each do |d|
        raise MapError, "#{key}: #{d} needs one {name} for the file name pattern" unless d.scan('{name}').size == 1
      end
    end
    raise MapError, 'job_requires: must map job names to lists of jobs' unless @job_requires.is_a?(Hash)
    @job_requires.each do |j, others|
      raise MapError, "job_requires.#{j}: not a job" unless @jobs.key?(j)
      Array(others).each { |o| raise MapError, "job_requires.#{j}: #{o} is not a job" unless @jobs.key?(o) }
    end
    raise MapError, 'rules: must be a list' unless @rules.is_a?(Array) && !@rules.empty?
    @rules.each_with_index do |rule, i|
      raise MapError, "rules[#{i}]: needs a name" unless rule.is_a?(Hash) && rule['name'].is_a?(String)
      where = "rules[#{i}] (#{rule['name']})"
      kinds = [rule.key?('paths'), rule.key?('match')].count(true)
      raise MapError, "#{where}: needs paths or match" if kinds.zero?
      if rule.key?('match') && !%w[family_files shared_files family_fixtures].include?(rule['match'])
        raise MapError, "#{where}: match must be family_files, shared_files or family_fixtures"
      end
      raise MapError, "#{where}: needs jobs, or all: true" unless rule['all'] == true || rule['jobs'].is_a?(Array)
      Array(rule['jobs']).each { |j| raise MapError, "#{where}: #{j} is not a job" unless @jobs.key?(j) }
      Array(rule['jobs']).each do |j|
        missing = Array(@job_requires[j]) - Array(rule['jobs'])
        raise MapError, "#{where}: #{j} needs #{missing.join(', ')} in the same rule (job_requires)" unless missing.empty?
      end
      fam = rule['families']
      unless fam.nil? || %w[all none].include?(fam)
        raise MapError, "#{where}: families must be all or none (a family rule takes its family from the path)"
      end
    end
  end

  def family_patterns
    @family_patterns ||= @families.flat_map do |family, stems|
      @family_dirs.flat_map { |d| stems.map { |s| [d.sub('{name}', s), family] } }
    end
  end

  def shared_patterns
    @shared_patterns ||= @shared_dirs.flat_map { |d| @shared_stems.map { |s| d.sub('{name}', s) } }
  end

  # The family a per-family file belongs to, or nil.
  # A name in shared_stems wins over a family's pattern (FlowchartModel is shared, though Flowchart*).
  def family_of_file(path)
    return nil if shared_file?(path)

    hit = family_patterns.find { |pattern, _| glob_match?(pattern, path) }
    hit && hit[1]
  end

  def shared_file?(path)
    shared_patterns.any? { |p| glob_match?(p, path) }
  end

  # The family of a conformance fixture path, by the runners' folder rule (Fixtures.familyOf in both
  # languages): mermaid-<family>, class-diagram, <family>-<anything>; nil for a shared folder.
  def family_of_fixture(path)
    m = %r{\Aconformance/fixtures/([^/]+)/}.match(path)
    return nil unless m

    top = m[1]
    family = if top.start_with?('mermaid-') then top.sub('mermaid-', '')
             elsif top == 'class-diagram' then 'class'
             else top.split('-', 2).first
             end
    @families.key?(family) ? family : nil
  end

  # The families whose code uses `family`'s (through `uses`, transitively), so a change to it runs
  # them too.
  def users_of(family)
    found = []
    todo = [family]
    until todo.empty?
      f = todo.shift
      @uses.each do |user, others|
        next unless Array(others).include?(f) && user != family && !found.include?(user)

        found << user
        todo << user
      end
    end
    found.sort
  end

  # [rule, family or nil] for the first rule that matches path, or nil when none does.
  def classify(path)
    @rules.each do |rule|
      case rule['match']
      when 'family_files'
        f = family_of_file(path)
        return [rule, f] if f
      when 'shared_files'
        return [rule, nil] if shared_file?(path)
      when 'family_fixtures'
        if path.start_with?('conformance/fixtures/')
          f = family_of_fixture(path)
          return [rule, f] if f
        end
      else
        return [rule, nil] if Array(rule['paths']).any? { |p| glob_match?(p, path) }
      end
    end
    nil
  end

  def core_source?(path)
    @core_sources.any? { |p| glob_match?(p, path) }
  end

  def test_source?(path)
    @test_sources.any? { |p| glob_match?(p, path) }
  end
end

# --- The guards -----------------------------------------------------------------------------------

# Source text without comments, string literals and Kotlin character literals, so prose that names
# another family is not a reference.
def code_only(text)
  text = text.gsub(/"""(?:.|\n)*?"""/, '""')
  text = text.gsub(%r{/\*(?:.|\n)*?\*/}, ' ')
  text = text.gsub(/'(?:\\.|[^'\\\n])'/, "' '")
  text = text.gsub(/"(?:\\.|[^"\\\n])*"/, '""')
  text.gsub(%r{//[^\n]*}, '')
end

# The names a file declares for other files to use: types at any depth, and top-level functions and
# properties. Private and fileprivate ones are left out unless include_private is set.
def declarations(text, lang, include_private: false)
  names = []
  code_only(text).each_line do |line|
    next if !include_private && line =~ /\b(?:private|fileprivate)\b/

    if lang == :kotlin
      line.scan(/\b(?:class|object|interface|typealias)\s+([A-Z][A-Za-z0-9_]*)/) { |m| names << m[0] }
      top = /\A(?:(?:public|internal|inline|const|suspend|operator|infix|tailrec|@\w+(?:\([^)]*\))?)\s+)*(?:fun|val|var)\s+(?:<[^>]*>\s*)?(?:[A-Z][\w.]*(?:<[^>]*>)?\??\.)?([A-Za-z_]\w*)/
    else
      line.scan(/\b(?:struct|class|enum|protocol|actor|typealias)\s+([A-Z][A-Za-z0-9_]*)/) { |m| names << m[0] }
      top = /\A(?:(?:public|internal|package|nonisolated|@\w+(?:\([^)]*\))?)\s+)*(?:func|let|var)\s+([A-Za-z_]\w*)/
    end
    names << Regexp.last_match(1) if line =~ top
  end
  names.uniq
end

def lang_of(path)
  return :kotlin if path.end_with?('.kt')
  return :swift if path.end_with?('.swift')

  nil
end

def tracked_files
  out, status = Open3.capture2('git', '-C', ROOT, 'ls-files', '-z')
  raise MapError, 'git ls-files failed' unless status.success?

  out.split("\0")
end

# Returns [errors, warnings].
def guards(map, files)
  errors = []
  warnings = []
  core = files.select { |f| map.core_source?(f) }
  core.each do |f|
    next if map.family_of_file(f) || map.shared_file?(f)

    warnings << "#{f} is core code that tools/ci/stages.yml does not map to a family or to the shared core; " \
                'a change to it runs everything. Add its name to a family or to shared_stems.'
  end

  # Who declares each name: a family, or :shared for any other source file of the same language.
  owners = Hash.new { |h, k| h[k] = {} }
  family_files = {}
  (core + files.select { |f| map.test_source?(f) }).each do |f|
    lang = lang_of(f)
    next unless lang

    text = File.read(File.join(ROOT, f), encoding: 'UTF-8')
    family = map.family_of_file(f)
    family_files[f] = [family, lang, text, declarations(text, lang, include_private: true)] if family
    declarations(text, lang).each { |n| (owners[[lang, n]][family || :shared] ||= []) << f }
  end

  family_files.each do |f, (family, lang, text, own)|
    allowed = [family] + Array(map.uses[family])
    # A name the file declares itself (a private type, say) is its own, whoever else declares it.
    used = code_only(text).scan(/\b[A-Za-z_]\w*\b/).uniq - own
    used.each do |name|
      by = owners[[lang, name]]
      next if by.nil? || by.empty? || by.size != 1

      owner = by.keys.first
      next if owner == :shared || allowed.include?(owner)

      errors << "#{f} (#{family}) uses #{name}, declared in #{owner}'s #{by[owner].first}. " \
                "Move it to shared code, or declare `#{family}: [#{owner}]` under uses: in tools/ci/stages.yml " \
                "so that a change to #{owner} also runs #{family}."
    end
  end
  [errors, warnings]
end

# --- Selection ------------------------------------------------------------------------------------

Selection = Struct.new(:jobs, :families, :full, :reasons, :skipped_reasons, :lines)

def select_all(map, reason)
  jobs = map.jobs.keys.map { |j| [j, true] }.to_h
  reasons = map.jobs.keys.map { |j| [j, ['full run']] }.to_h
  Selection.new(jobs, 'all', true, reasons, {}, ["Full run: #{reason}."])
end

def select_for(map, files, warnings)
  jobs = map.jobs.keys.map { |j| [j, false] }.to_h
  reasons = Hash.new { |h, k| h[k] = [] }
  families = []
  all_families = false
  everything = nil
  lines = []

  files.each do |f|
    hit = map.classify(f)
    if hit.nil?
      unmapped = "#{f} matches no rule in tools/ci/stages.yml"
      unmapped += ' (core code: add it to a family or to shared_stems)' if map.core_source?(f)
      warnings << "#{unmapped}; running everything."
      everything ||= "`#{f}` is not in the map"
      lines << "- `#{f}`: no rule, so everything runs"
      next
    end
    rule, family = hit
    label = family ? "#{rule['name']} (#{family})" : rule['name']
    lines << "- `#{f}`: #{label}"
    warnings << "#{f}: #{rule['warning']}" if rule['warning']
    if rule['all']
      everything ||= "`#{f}` is in \"#{rule['name']}\""
      next
    end
    rule['jobs'].each do |j|
      jobs[j] = true
      reasons[j] << label unless reasons[j].include?(label)
    end
    if family
      families << family
      families.concat(map.users_of(family))
    elsif rule['families'] == 'all'
      all_families = true
    end
  end

  return select_all(map, "#{everything}, so everything runs").tap { |s| s.lines = lines + s.lines } if everything

  fam = if all_families then 'all'
        elsif families.empty? then 'none'
        else families.uniq.sort.join(',')
        end
  skipped = jobs.reject { |_, on| on }.keys.map { |j| [j, 'no changed file needs it'] }.to_h
  Selection.new(jobs, fam, false, reasons, skipped, lines)
end

# --- Output ---------------------------------------------------------------------------------------

def report(map, sel, files, warnings, errors)
  out = []
  out << '## Stage-aware CI'
  out << ''
  if sel.full
    out << sel.lines.last
  else
    out << "#{files.size} changed file(s); only the jobs they need run (tools/ci/stages.yml). " \
           'Pushes to main, the nightly run and manual runs run everything, as does a pull request ' \
           'labelled `full-ci` or with `[full-ci]` in its title or head commit message.'
  end
  out << ''
  out << "Conformance families (MERFOLK_FAMILIES): `#{sel.families}`" \
         "#{sel.families == 'none' ? ' (the shared fixtures only)' : ''}"
  out << ''
  out << '| Job | Runs | Why |'
  out << '|---|---|---|'
  map.jobs.each do |job, description|
    why = sel.jobs[job] ? sel.reasons[job].join('; ') : sel.skipped_reasons[job]
    out << "| `#{job}`: #{description} | #{sel.jobs[job] ? 'yes' : 'skipped'} | #{why} |"
  end
  unless warnings.empty?
    out << ''
    out << '### Warnings'
    warnings.uniq.each { |w| out << "- #{w}" }
  end
  unless errors.empty?
    out << ''
    out << '### Errors'
    errors.uniq.each { |e| out << "- #{e}" }
  end
  body = sel.full ? sel.lines[0...-1] : sel.lines
  unless body.empty?
    out << ''
    out << '<details><summary>Changed files and the rule each one took</summary>'
    out << ''
    out.concat(body)
    out << ''
    out << '</details>'
  end
  out.join("\n") + "\n"
end

def write_outputs(sel)
  path = ENV['GITHUB_OUTPUT']
  return if path.nil? || path.empty?

  File.open(path, 'a') do |io|
    sel.jobs.each { |job, on| io.puts "#{job}=#{on}" }
    io.puts "families=#{sel.families}"
    io.puts "full=#{sel.full}"
  end
end

def annotate(warnings, errors)
  return unless ENV['GITHUB_ACTIONS'] == 'true'

  warnings.uniq.each { |w| puts "::warning title=stage map::#{w}" }
  errors.uniq.each { |e| puts "::error title=stage map::#{e}" }
end

def changed_files(base)
  out, err, status = Open3.capture3('git', '-C', ROOT, 'diff', '--name-only', '--no-renames', "#{base}...HEAD")
  raise MapError, "git diff #{base}...HEAD failed: #{err.strip}" unless status.success?

  out.lines.map(&:strip).reject(&:empty?)
end

def main(argv)
  mode = nil
  base = nil
  files = []
  reason = 'requested'
  until argv.empty?
    arg = argv.shift
    case arg
    when '--base' then mode = :base; base = argv.shift or abort('--base needs a revision')
    when '--files' then mode = :files; files.concat(argv.shift(argv.size))
    when '--all' then mode = :all
    when '--reason' then reason = argv.shift or abort('--reason needs text')
    when '--lint' then mode = :lint
    else abort("unknown argument #{arg}; see the header of tools/ci/affected.rb")
    end
  end
  abort('usage: affected.rb --base REV | --files PATH... | --all [--reason WHY] | --lint') unless mode

  map = StageMap.new(MAP_PATH)
  errors, warnings = guards(map, tracked_files)

  if mode == :lint
    annotate(warnings, errors)
    warnings.each { |w| warn "warning: #{w}" }
    errors.each { |e| warn "error: #{e}" }
    puts "stage map: #{errors.size} error(s), #{warnings.size} warning(s)"
    return errors.empty? ? 0 : 1
  end

  files = changed_files(base) if mode == :base
  sel = mode == :all ? select_all(map, reason) : select_for(map, files, warnings)
  text = report(map, sel, files, warnings, errors)
  puts text
  summary = ENV['GITHUB_STEP_SUMMARY']
  File.open(summary, 'a') { |io| io.write(text) } if summary && !summary.empty?
  write_outputs(sel)
  annotate(warnings, errors)
  errors.empty? ? 0 : 1
rescue MapError, Psych::Exception => e
  warn "affected.rb: #{e.message}"
  puts '::error title=stage map::' + e.message if ENV['GITHUB_ACTIONS'] == 'true'
  1
end

exit(main(ARGV.dup)) if $PROGRAM_NAME == __FILE__
