# frozen_string_literal: true

require 'yaml'
require 'set'

# Scope: this project's literal Spring MVC mappings. A dynamic route needs a
# corresponding update to this check so it cannot silently fall out of coverage.
Dir.chdir(File.expand_path('..', __dir__))
spec = YAML.safe_load_file('02-设计/openapi.yaml', aliases: false)
declared = Set.new
operation_ids = Set.new
spec.fetch('paths').each do |path, methods|
  methods.each do |verb, operation|
    next unless %w[get post patch put delete].include?(verb)
    id = operation.fetch('operationId')
    abort "重复操作 #{id}" unless operation_ids.add?(id)
    declared.add("#{verb} #{path}")
  end
end

def verify_refs(node, root)
  case node
  when Hash
    if node.key?('$ref')
      ref = node.fetch('$ref')
      ref.delete_prefix('#/').split('/').reduce(root) { |obj, key| obj.fetch(key) }
    end
    node.each_value { |child| verify_refs(child, root) }
  when Array
    node.each { |child| verify_refs(child, root) }
  end
end
verify_refs(spec, spec)

implemented = Set.new
Dir.glob('*/src/main/java/**/*Controller.java').each do |file|
  source = File.read(file)
  root = source[/@RequestMapping\("([^"]+)"/, 1]
  next unless root&.start_with?('/api')
  source.scan(/@(Post|Get|Put|Patch|Delete)Mapping(?:\((?:path = )?"([^"]+)")?/) do |verb, path|
    implemented.add("#{verb.downcase} #{root.delete_prefix('/api')}#{path}")
  end
end
abort '未找到 Spring 路由' if implemented.empty?
abort "缺少文档 #{(implemented - declared).to_a}，缺少实现 #{(declared - implemented).to_a}" unless implemented == declared
puts "PASS #{declared.length} routes, unique operation IDs and local schema references"
