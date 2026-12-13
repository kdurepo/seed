/* Sample data for off-device previews only (loaded when no phone/PC/watch bridge is present). */
(function () {
  const now = Date.now();
  const nodes = [
    { id: 'pc-7f3a', name: '작업실 PC', kind: 'pc', status: 'approved', online: true, busy: true, workspace: 'C:/dev/seed', mcp: ['github', 'filesystem'], shareAi: true,
      tools: [{ name: 'system_info', label: '시스템' }, { name: 'git_status', label: 'Git 상태' }, { name: 'lock_screen', label: '화면 잠금' }, { name: 'list_dir', label: '파일 목록' }, { name: 'notify', label: 'PC 알림', parameters: { required: ['text'] } }, { name: 'open_url', label: '링크 열기', parameters: { required: ['url'] } }] },
    { id: 'phone-21c0', name: '갤럭시 S25', kind: 'phone', status: 'approved', online: true, battery: 82, shareAi: true,
      tools: [{ name: 'flashlight', label: '손전등' }, { name: 'find_phone', label: '폰 찾기' }, { name: 'media', label: '재생/정지' }, { name: 'set_timer', label: '타이머', parameters: { required: ['minutes'] } }, { name: 'set_alarm', label: '알람', parameters: { required: ['time'] } }, { name: 'battery', label: '배터리' }] },
    { id: 'pc-91bd', name: '노트북', kind: 'pc', status: 'pending', online: true }
  ];
  const tasks = [
    { id: 't3a9', node: 'pc-7f3a', nodeName: '작업실 PC', text: 'seed 레포 테스트 돌리고 실패하는 거 고쳐줘', state: 'running', steps: [{ kind: 'tool', text: 'run_shell  gradle :hubcore:test' }, { kind: 'step', text: 'HubCoreTest 통과, PersonalModelTest 1건 실패' }, { kind: 'tool', text: 'read_file  app/src/test/java/app/s/wear/PersonalModelTest.java' }, { kind: 'tool', text: 'edit_file  PersonalModel.java' }, { kind: 'tool', text: 'run_shell  gradle :app:testDebugUnitTest' }] },
    { id: 't2b1', node: 'phone-21c0', nodeName: '갤럭시 S25', text: '내일 7시 알람 맞춰줘', state: 'done', steps: [{ kind: 'tool', text: 'set_alarm {"time":"07:00"}' }, { kind: 'done', text: '오전 7:00 알람을 맞췄어요.' }], result: '오전 7:00 알람을 맞췄어요.' },
    { id: 't1c4', node: 'pc-7f3a', nodeName: '작업실 PC', text: 'github 이슈 중에 bug 라벨 요약', state: 'done', steps: [{ kind: 'tool', text: 'mcp_github__list_issues {"labels":["bug"]}' }, { kind: 'done', text: '열린 bug 이슈 3개' }], result: '열린 bug 이슈 3개' }
  ];
  const m = (i, ch, role, who, text, task, ago) => ({ id: 'd' + i, ch, role, who, text, task, ts: now - ago * 60000 });
  window.demoApp = function (kind) {
    const pc = kind === 'pc';
    const self = pc ? { id: 'pc-7f3a', name: '작업실 PC', kind: 'pc', status: 'approved', llm: 'shared', base: 'https://api.example.com/v1', model: 'agent-large' }
                    : { id: 'phone-21c0', name: '갤럭시 S25', kind: 'phone', status: 'approved', llm: 'shared' };
    window.DEMO_CONFIG = { phone: '192.168.0.12:47800', code: 'K7QM-3XPA-W9RD', workspace: 'C:/dev/seed', shell: 'ask', mcpServers: { github: { command: 'npx', args: ['-y', '@modelcontextprotocol/server-github'] } } };
    return {
      self, master: { nodes, tasks },
      msgs: [
        m(1, 'jarvis', 'system', 'S', '노트북이 연결을 요청했어요. 워치에서 허락해 주세요.', null, 52),
        m(2, 'jarvis', 'user', '워치', '내일 아침 7시에 알람 맞춰주고 PC에서 seed 테스트 돌려서 실패하면 고쳐줘', null, 9),
        m(3, 'jarvis', 'bot', '자비스', '폰에 오전 7시 알람을 맞췄고, 작업실 PC에게 테스트와 수정을 맡겼어요. 끝나면 알려 드릴게요!', null, 9),
        m(4, 'node:phone-21c0', 'user', '자비스', '내일 7시 알람 맞춰줘', 't2b1', 9),
        m(5, 'node:phone-21c0', 'node', '갤럭시 S25', '오전 7:00 알람을 맞췄어요.', 't2b1', 9),
        m(6, 'node:pc-7f3a', 'user', '자비스', 'github 이슈 중에 bug 라벨 요약', 't1c4', 40),
        m(7, 'node:pc-7f3a', 'node', '작업실 PC', '열린 bug 이슈는 3개예요. 워치 재연결 끊김, 알림 두 번 뜸, 빌드 경고 정리.', 't1c4', 39),
        m(8, 'node:pc-7f3a', 'user', '워치', 'seed 레포 테스트 돌리고 실패하는 거 고쳐줘', 't3a9', 8),
        m(9, 'jarvis', 'user', self.name, 'PC 지금 뭐 하고 있어?', null, 3),
        m(10, 'jarvis', 'bot', '자비스', '작업실 PC가 PersonalModelTest 실패 원인을 고친 뒤 테스트를 다시 돌리고 있어요.', null, 3)
      ],
      approvals: pc ? [{ id: 'a1', title: '', detail: 'gradle :app:testDebugUnitTest   (s-watch)' }] : [],
      mcp: pc ? [{ name: 'github', status: 'ready', tools: 26 }, { name: 'filesystem', status: 'ready', tools: 11 }] : null,
      gateway: pc ? null : { on: true, addr: '192.168.0.12:47800', code: 'K7QM-3XPA-W9RD', clients: [{ id: 'pc-7f3a', name: '작업실 PC' }] }
    };
  };
  window.demoWatch = function () { return { ai: { ready: true, model: 'agent', remember: true }, nodes, tasks }; };
})();
