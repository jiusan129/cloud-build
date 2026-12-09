// mock/pet.js 宠物档案（对应 pet_profile 表）
const pets = [
  {
    id: 'PET001',
    name: '布丁',
    species: '猫',
    breed: '布偶猫',
    gender: '母',
    ageMonth: 26,
    weight: 4.2,
    vaccinated: true,
    color: '#F3D6BC',
    habit: '怕生，避免与其他宠物同舱',
    avatar: ''
  },
  {
    id: 'PET002',
    name: '可乐',
    species: '狗',
    breed: '金毛寻回犬',
    gender: '公',
    ageMonth: 48,
    weight: 28.6,
    vaccinated: true,
    color: '#E8C9A0',
    habit: '晕车，行车需平稳，每 2 小时喂水',
    avatar: ''
  },
  {
    id: 'PET003',
    name: '煤球',
    species: '猫',
    breed: '英国短毛猫',
    gender: '公',
    ageMonth: 14,
    weight: 3.8,
    vaccinated: false,
    color: '#D8D8D8',
    habit: '胆囊敏感，需控制进食量',
    avatar: ''
  }
]

module.exports = { pets }
