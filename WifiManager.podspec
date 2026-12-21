Pod::Spec.new do |s|
  s.name = 'WifiManager'
  s.version = '4.0.0'
  s.summary = 'Native Wi-Fi management for Capacitor on Android and iOS'
  s.license = { :type => 'Apache-2.0', :file => 'LICENSE' }
  s.author = { 'Suneet Jain' => 'suneetjain@outlook.de' }
  s.homepage = 'https://github.com/jainsuneet/capacitor-wifi-manager'
  s.source = { :git => 'https://github.com/jainsuneet/capacitor-wifi-manager.git', :tag => s.version.to_s }
  s.source_files = 'ios/Sources/WifiManagerPlugin/**/*.swift'
  s.ios.deployment_target = '15.0'
  s.dependency 'Capacitor'
end